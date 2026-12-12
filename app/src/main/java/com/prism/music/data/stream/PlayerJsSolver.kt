package com.prism.music.data.stream

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import androidx.javascriptengine.EvaluationFailedException
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * Solves the challenges in signed-in stream URLs (the "s" signature and the "n" throttling parameter)
 * with YouTube's own player JS. NewPipe's regexes no longer find those functions, so this runs yt-dlp's
 * EJS solver (assets/ejs, Unlicense), which finds them in the player's syntax tree, on WebView's V8:
 * through androidx.javascriptengine on Android 8.0+, and in a hidden WebView on Android 7.x, where the
 * sandbox library doesn't run. Blocking: never call it on the main thread.
 */
class PlayerJsSolver(private val context: Context, private val http: OkHttpClient) {
    /** [variant]: which of [VARIANTS] the code is. */
    private class Player(val id: String, val code: String, val sts: Int, val variant: Int = 0)

    /** Where the solver JS runs. Evaluations return the script's result as a string. */
    private interface Engine {
        fun evaluate(script: String, timeoutS: Long): String
        /** For the ~2.5 MB player, which needs special handling on older sandboxes. */
        fun evaluateLarge(script: String, timeoutS: Long): String = evaluate(script, timeoutS)
        fun close()
    }

    private val lock = Any()
    /** The latest player and the one before it, so songs resolved just before a player change still decipher. */
    private val players = LinkedHashMap<String, Player>()
    private var latestId: String? = null
    private var checkedAt = 0L
    private var engine: Engine? = null
    /** The player whose solvers the engine holds. */
    private var loadedId: String? = null

    /** The current player's id and signature timestamp; player requests send the timestamp so their ciphers match it. */
    fun currentPlayer(): Pair<String, Int> = synchronized(lock) { latest().let { it.id to it.sts } }

    /** Solves [sig] and [n] (either may be null) with player [playerId]'s functions. */
    fun solve(playerId: String, sig: String?, n: String?): Pair<String?, String?> = synchronized(lock) {
        check(Looper.myLooper() != Looper.getMainLooper()) { "PlayerJsSolver.solve on the main thread" }
        val js = engineFor(playerId)
        val args = buildJsonArray { add(sig); add(n) }.toString()
        val out = Json.parseToJsonElement(js.evaluate("prismSolve.apply(null, $args)", SOLVE_TIMEOUT_S)) as JsonObject
        out["error"]?.jsonPrimitive?.contentOrNull?.let { throw IOException("Player JS: $it") }
        out["sig"]?.jsonPrimitive?.contentOrNull to out["n"]?.jsonPrimitive?.contentOrNull
    }

    private fun latest(): Player {
        val now = System.currentTimeMillis()
        val known = latestId?.let { players[it] }
        if (known != null && now - checkedAt < RECHECK_MS) return known
        val id = try {
            PLAYER_ID.find(get("https://www.youtube.com/iframe_api"))?.groupValues?.get(1) ?: throw IOException("No player id in iframe_api")
        } catch (e: IOException) {
            return known ?: throw e
        }
        checkedAt = now
        latestId = id
        return player(id)
    }

    private fun player(id: String, from: Int = 0): Player {
        players[id]?.let { if (it.variant >= from) return it }
        var last: IOException? = null
        for (v in from until VARIANTS.size) {
            val p = try {
                val code = get(playerUrl(id, VARIANTS[v]))
                val sts = STS.find(code)?.groupValues?.get(1)?.toInt() ?: throw IOException("No signature timestamp in player $id (${VARIANTS[v]})")
                Player(id, code, sts, v)
            } catch (e: IOException) { last = e; continue }
            players[id] = p
            while (players.size > 2) players.remove(players.keys.first { it != id })
            return p
        }
        throw last ?: IOException("No player $id")
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", DESKTOP_UA).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for $url")
            return r.body.string()
        }
    }

    private fun engineFor(playerId: String): Engine {
        engine?.let { if (loadedId == playerId) return it }
        var p = player(playerId)
        while (true) {
            val js = engine ?: newEngine()
            val result = js.evaluateLarge("prismLoad(${JsonPrimitive(p.code)})", LOAD_TIMEOUT_S)
            if (result == "ok") {
                loadedId = playerId
                return js
            }
            // This copy of the player doesn't load in EJS: the next variant, if there is one (yt-dlp #18123).
            if (p.variant + 1 >= VARIANTS.size) throw IOException("Player JS $playerId: $result")
            Log.w("PlayerJsSolver", "Player $playerId (${VARIANTS[p.variant]}) didn't load: ${result.take(120)}; trying ${VARIANTS[p.variant + 1]}")
            p = player(playerId, p.variant + 1)
        }
    }

    private fun newEngine(): Engine {
        // androidx.javascriptengine needs Android 8.0 (its sandbox runs in WebView's isolated process); Android 7.x
        // gets the same V8 through a hidden WebView instead.
        val js: Engine = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) SandboxEngine() else WebViewEngine()
        engine = js
        loadedId = null
        val lib = context.assets.open("ejs/yt.solver.lib.min.js").use { it.readBytes().decodeToString() }
        val core = context.assets.open("ejs/yt.solver.core.min.js").use { it.readBytes().decodeToString() }
        js.evaluate("$LOCALE_GUARD\n$lib\nvar meriyah = lib.meriyah, astring = lib.astring;\n$core\n$GLUE", LOAD_TIMEOUT_S)
        return js
    }

    /** The solver's heap: 512 MB, or 256 MB on a phone with under 4 GB of memory or marked low-RAM. */
    private fun heapBytes(): Long {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val small = am?.isLowRamDevice == true || info.totalMem in 1 until 4L * 1024 * 1024 * 1024
        return (if (small) 256L else 512L) * 1024 * 1024
    }

    /** Android 8.0+: an isolate in androidx.javascriptengine's sandbox (WebView's V8 in its own process). */
    @RequiresApi(Build.VERSION_CODES.O)
    private inner class SandboxEngine : Engine {
        private val sandbox: JavaScriptSandbox
        private val isolate: JavaScriptIsolate

        init {
            if (!JavaScriptSandbox.isSupported()) throw StreamException("Update Android System WebView to play this song")
            val sb = try {
                JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext).get(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            } catch (e: ExecutionException) {
                throw IOException("Couldn't start the JavaScript sandbox", e.cause)
            }
            sandbox = sb
            // A heap of its own, set outright: left to the sandbox's default, it was killed for running out of memory while
            // EJS parsed YouTube's 2.5 MB player (GitHub #179, a OnePlus on Android 16: "isolate exceeded its heap memory
            // limit", every Premium and account-only song failed). Phones with little memory get less.
            isolate = try {
                sb.createIsolate(IsolateStartupParameters().apply {
                    if (sb.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) setMaxHeapSizeBytes(heapBytes())
                })
            } catch (e: Exception) {
                runCatching { sb.close() }
                throw e
            }
        }

        override fun evaluate(script: String, timeoutS: Long): String = await(isolate.evaluateJavaScriptAsync(script), timeoutS)

        /** The player is ~2.5 MB, past the binder limit older sandboxes have, so it goes through a file there. */
        override fun evaluateLarge(script: String, timeoutS: Long): String {
            if (sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) {
                return evaluate(script, timeoutS)
            }
            if (!sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_FROM_FD)) {
                throw StreamException("Update Android System WebView to play this song")
            }
            val file = File(context.cacheDir, "player-solver.js")
            try {
                file.writeText(script)
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    await(isolate.evaluateJavaScriptAsync(fd), timeoutS)
                }
            } finally {
                file.delete()
            }
        }

        /** Waits for an evaluation; anything but a JS exception means the isolate is gone or stuck, so it's dropped. */
        private fun await(future: java.util.concurrent.Future<String>, timeoutS: Long): String = try {
            future.get(timeoutS, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            if (e.cause !is EvaluationFailedException) reset()
            throw IOException("Player JS failed: ${e.cause?.message}", e.cause)
        } catch (e: Exception) {
            reset()
            throw IOException("Player JS failed: $e", e)
        }

        override fun close() {
            runCatching { isolate.close() }
            runCatching { sandbox.close() }
        }
    }

    /**
     * Android 7.x: androidx.javascriptengine doesn't run there, so the solver runs in a WebView that is never shown,
     * on an empty page. WebView has to be used on the main thread; callers wait here on their own (background) thread.
     * The global functions the solver defines stay on the page between evaluations, as they do in an isolate.
     */
    private inner class WebViewEngine : Engine {
        private val main = Handler(Looper.getMainLooper())
        /** Only touched on the main thread. */
        private var web: WebView? = null

        init {
            val ready = CompletableFuture<Unit>()
            main.post {
                try {
                    @SuppressLint("SetJavaScriptEnabled") // only Prism's own solver and YouTube's player code run here
                    val w = WebView(context.applicationContext).apply {
                        settings.javaScriptEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) { ready.complete(Unit) }
                            // Nothing leaves this page: the solver only computes. (Not blockNetworkLoads: with it, the
                            // empty page itself turned into Chrome's error page, and the solver's functions went with it.)
                            override fun shouldInterceptRequest(
                                view: WebView?, request: android.webkit.WebResourceRequest?,
                            ): android.webkit.WebResourceResponse? =
                                if (request?.url?.scheme in setOf("http", "https")) {
                                    android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                                } else null
                            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?) = true
                        }
                    }
                    web = w
                    w.loadDataWithBaseURL(null, "<!DOCTYPE html><html><body></body></html>", "text/html", "utf-8", null)
                } catch (e: Throwable) {
                    ready.completeExceptionally(e)
                }
            }
            try {
                ready.get(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            } catch (e: Exception) {
                close()
                val cause = (e as? ExecutionException)?.cause ?: e
                throw IOException("Couldn't start a WebView for the player JS: $cause", cause)
            }
        }

        override fun evaluate(script: String, timeoutS: Long): String {
            val result = CompletableFuture<String>()
            main.post {
                val w = web
                if (w == null) result.completeExceptionally(IOException("The player JS WebView is closed"))
                else w.evaluateJavascript(script) { result.complete(it) }
            }
            val json = try {
                result.get(timeoutS, TimeUnit.SECONDS)
            } catch (e: Exception) {
                // Gone or stuck: drop it, as the sandbox does.
                reset()
                val cause = (e as? ExecutionException)?.cause ?: e
                throw IOException("Player JS failed: $cause", cause)
            }
            // WebView hands back the result as JSON: a string comes quoted; a thrown exception or undefined is null.
            return when (val value = json?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }) {
                null, JsonNull -> throw IOException("Player JS failed: no result")
                is JsonPrimitive -> value.content
                else -> value.toString()
            }
        }

        override fun close() {
            main.post {
                web?.let { runCatching { it.stopLoading(); it.destroy() } }
                web = null
            }
        }
    }

    /** Lets the engine go (the self-test's own solver, once it has solved its one signature). */
    fun close() = synchronized(lock) { reset() }

    private fun reset() {
        val js = engine
        engine = null
        loadedId = null
        runCatching { js?.close() }
    }

    companion object {
        private val PLAYER_ID = Regex("""player\\?/([0-9a-fA-F]{8})\\?/""")
        private val STS = Regex("""(?:signatureTimestamp|sts)\s*:\s*(\d{5})""")

        /**
         * The copies of a player Prism asks for, in order. Since 23 November 2026 the desktop copy (`player_ias`) of
         * players 05a4ffc0, b485e332, b17b74e6 and 92eef845 stops EJS ("a.addOnDisposeCallback is not a function"), so
         * no signed-in link could be unlocked: Premium's 256 kbps fell back to the usual stream, and songs only the
         * account may play failed. yt-dlp 2026.11.23 asks for the TV copy instead (yt-dlp #18123, #18124); the
         * desktop copy stays as the fallback.
         */
        internal val VARIANTS = listOf("tv-player-ias.vflset/tv-player-ias.js", "player_ias.vflset/en_US/base.js")

        internal fun playerUrl(id: String, variant: String) = "https://www.youtube.com/s/player/$id/$variant"
        private const val RECHECK_MS = 60 * 60_000L
        private const val CONNECT_TIMEOUT_S = 20L
        private const val LOAD_TIMEOUT_S = 60L
        private const val SOLVE_TIMEOUT_S = 15L

        /**
         * The sandbox's V8 can come without locale data, and then every locale call throws "Internal error. Icu
         * error." YouTube's player 6b2fce74 calls `Number.toLocaleString` while it loads, so no ciphered link could
         * be solved: Premium quality and every song only the account may play failed (GitHub #179). Each locale call
         * falls back to its plain form when the real one throws; with locale data present nothing changes.
         */
        internal val LOCALE_GUARD = """
            (function () {
              function guard(proto, name, plain) {
                var real = proto && proto[name];
                if (typeof real !== "function") return;
                proto[name] = function () {
                  try { return real.apply(this, arguments); } catch (e) { return plain.apply(this, arguments); }
                };
              }
              guard(Number.prototype, "toLocaleString", function () { return String(Number(this)); });
              guard(typeof BigInt === "function" ? BigInt.prototype : null, "toLocaleString", function () { return String(this); });
              guard(Array.prototype, "toLocaleString", function () { return this.join(","); });
              guard(String.prototype, "toLocaleUpperCase", function () { return String(this).toUpperCase(); });
              guard(String.prototype, "toLocaleLowerCase", function () { return String(this).toLowerCase(); });
              guard(String.prototype, "localeCompare", function (other) {
                var a = String(this), b = String(other);
                return a < b ? -1 : a > b ? 1 : 0;
              });
              guard(String.prototype, "normalize", function () { return String(this); });
              guard(Date.prototype, "toLocaleString", function () { return this.toISOString(); });
              guard(Date.prototype, "toLocaleDateString", function () { return this.toISOString().slice(0, 10); });
              guard(Date.prototype, "toLocaleTimeString", function () { return this.toISOString().slice(11, 19); });
              if (typeof Intl === "object" && Intl) {
                ["NumberFormat", "DateTimeFormat", "Collator", "PluralRules", "RelativeTimeFormat", "ListFormat", "Segmenter"].forEach(function (k) {
                  var Real = Intl[k];
                  if (typeof Real !== "function") return;
                  try { new Real(); return; } catch (e) {}
                  Intl[k] = function () {
                    return {
                      format: function (v) { return String(v); },
                      formatToParts: function (v) { return [{ type: "literal", value: String(v) }]; },
                      compare: function (a, b) { a = String(a); b = String(b); return a < b ? -1 : a > b ? 1 : 0; },
                      select: function () { return "other"; },
                      segment: function (s) { return [{ segment: String(s), index: 0, input: String(s) }]; },
                      resolvedOptions: function () { return { locale: "en-US" }; },
                    };
                  };
                  Intl[k].supportedLocalesOf = function () { return ["en-US"]; };
                });
              }
            })();
        """.trimIndent()

        /**
         * prismLoad preprocesses a player with EJS and keeps its solvers (what EJS's getFromPrepared does
         * with a preprocessed player), so each solve is just two calls. Results are always strings.
         */
        private val GLUE = """
            var prismSolvers = null;
            function prismLoad(code) {
              try {
                var out = jsc({ type: "player", player: code, requests: [], output_preprocessed: true });
                if (out.type !== "result") return String(out.error).slice(0, 2000);
                var r = { n: null, sig: null };
                Function("_result", out.preprocessed_player)(r);
                if (!r.sig) return "no signature function found";
                prismSolvers = r;
                return "ok";
              } catch (e) {
                return String((e && e.stack) || e).slice(0, 2000);
              }
            }
            function prismSolve(sig, n) {
              try {
                return JSON.stringify({
                  sig: sig == null ? null : prismSolvers.sig(sig),
                  n: n == null || !prismSolvers.n ? n : prismSolvers.n(n),
                });
              } catch (e) {
                return JSON.stringify({ error: String(e).slice(0, 2000) });
              }
            }
            "ready";
        """.trimIndent()
    }
}
