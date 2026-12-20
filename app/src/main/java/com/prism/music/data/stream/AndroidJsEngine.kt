package com.prism.music.data.stream

import android.content.Context
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.javascriptengine.EvaluationFailedException
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.IsolateTerminatedException
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import androidx.javascriptengine.MemoryLimitExceededException
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * The phone's [JsEngine] for [PlayerJsSolver] (in :core): WebView's V8 through androidx.javascriptengine, each context an
 * isolate with a heap of its own. yt-dlp's EJS comes from assets/ejs.
 */
class AndroidJsEngine(private val context: Context) : JsEngine {
    override fun checkThread() {
        check(Looper.myLooper() != Looper.getMainLooper()) { "PlayerJsSolver.solve on the main thread" }
    }

    override fun ejs(name: String): String = context.assets.open("ejs/$name").use { it.readBytes().decodeToString() }

    override fun open(): JsContext {
        if (!JavaScriptSandbox.isSupported()) throw StreamException("Update Android System WebView to play this song")
        val connecting = JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext)
        val sb = try {
            connecting.get(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw IOException("Couldn't start the JavaScript sandbox", e.cause)
        } catch (e: Exception) {
            // Given up on (the song was skipped, or it took too long): let go once it does connect, or the next one can't.
            connecting.addListener({ runCatching { connecting.get().close() } }, Runnable::run)
            if (e is InterruptedException) Thread.currentThread().interrupt()
            throw IOException("Couldn't start the JavaScript sandbox", e)
        }
        // A heap of its own, set outright: left to the sandbox's default, it was killed for running out of memory while
        // EJS parsed YouTube's 2.5 MB player (GitHub #179, a OnePlus on Android 16: "isolate exceeded its heap memory
        // limit", every Premium and account-only song failed). Phones with little memory get less.
        val iso = try {
            sb.createIsolate(IsolateStartupParameters().apply {
                if (sb.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) setMaxHeapSizeBytes(heapBytes())
            })
        } catch (e: Exception) {
            runCatching { sb.close() }
            throw e
        }
        return Isolate(sb, iso)
    }

    /** The solver's heap: 512 MB, or 256 MB on a phone with under 4 GB of memory or marked low-RAM. */
    private fun heapBytes(): Long {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val small = am?.isLowRamDevice == true || info.totalMem in 1 until 4L * 1024 * 1024 * 1024
        return (if (small) 256L else 512L) * 1024 * 1024
    }

    /** One isolate in its own sandbox connection; closing it lets both go. */
    private inner class Isolate(private val sandbox: JavaScriptSandbox, private val iso: JavaScriptIsolate) : JsContext {
        override val returnsLarge: Boolean
            get() = sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)

        override fun evaluate(script: String, timeoutS: Long, large: Boolean): String =
            if (large) evaluateLarge(script, timeoutS) else await(iso.evaluateJavaScriptAsync(script), timeoutS)

        /** The player is ~2.5 MB, past the binder limit older sandboxes have, so it goes through a file there. */
        private fun evaluateLarge(script: String, timeoutS: Long): String {
            if (sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) {
                return await(iso.evaluateJavaScriptAsync(script), timeoutS)
            }
            if (!sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_FROM_FD)) {
                throw StreamException("Update Android System WebView to play this song")
            }
            val file = File(context.cacheDir, "player-solver.js")
            try {
                file.writeText(script)
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    await(iso.evaluateJavaScriptAsync(fd), timeoutS)
                }
            } finally {
                file.delete()
            }
        }

        /**
         * Waits for an evaluation. A JS exception is a [JsScriptException] (the isolate is still good); a
         * [JsContextGoneException] means its process was ended; anything else that it's stuck. [PlayerJsSolver] drops it then.
         */
        private fun await(future: java.util.concurrent.Future<String>, timeoutS: Long): String = try {
            future.get(timeoutS, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw jsFailure(e.cause)
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            throw IOException("Player JS failed: $e", e)
        }

        override fun close() {
            runCatching { iso.close() }
            runCatching { sandbox.close() }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_S = 20L
    }
}

/**
 * What an evaluation's failure means ([PlayerJsSolver]): the script threw; the sandbox's process was ended, so a fresh one
 * will do; or anything else. Running out of the isolate's own memory ends it too, but would again in a fresh one.
 */
internal fun jsFailure(cause: Throwable?): IOException = when (cause) {
    is EvaluationFailedException -> JsScriptException("Player JS failed: ${cause.message}", cause)
    is MemoryLimitExceededException -> IOException("Player JS ran out of memory: ${cause.message}", cause)
    is IsolateTerminatedException -> JsContextGoneException("Player JS failed: ${cause.message}", cause)
    else -> IOException("Player JS failed: ${cause?.message}", cause)
}
