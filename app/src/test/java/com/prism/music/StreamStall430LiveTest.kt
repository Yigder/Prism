package com.prism.music

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.prefs.SettingsRepository
import com.prism.music.data.stream.StreamResolver
import com.prism.music.data.stream.YouTubeStreamInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * I430 / I425 (1.9.1), live against YouTube, signed out: a song's link read the way the phone reads it after Load ahead
 * saved its first 320 KB (bytes 0..327679 first, the rest from 327680 a moment later), beside the same link read
 * straight through. GitHub #812's log had every such link refused at byte 327680.
 */
@Category(LiveNetwork::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamStall430LiveTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    /** As the phone's streamHttp: googlevideo's links go through the interceptor, in 1 MiB chunks. */
    private val streamHttp = http.newBuilder().addInterceptor(YouTubeStreamInterceptor(http)).build()
    private val time = SimpleDateFormat("HH:mm:ss.SSS")

    /** The songs of #812's log. */
    private val songs = listOf("ehi6ctTHnKc", "QdjNZCuMhSA", "RuLK5kA-Umc", "jS_47ws4LXI", "c7D0F2ACkuk")

    private fun log(line: String) = println("[430 live] ${time.format(Date())} $line")

    /** Reads [range] of [url] (up to [max] bytes); the code and the bytes read, or the failure. */
    private fun read(url: String, range: String, max: Long): String {
        val req = Request.Builder().url(url).header("Range", "bytes=$range").build()
        return runCatching {
            streamHttp.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use "HTTP ${r.code}"
                val src = r.body.source()
                var got = 0L
                val buf = okio.Buffer()
                while (got < max) {
                    val n = src.read(buf, minOf(65_536L, max - got))
                    if (n < 0) break
                    got += n
                    buf.clear()
                }
                "HTTP ${r.code}, $got bytes"
            }
        }.getOrElse { "failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun visionOsLink(tube: InnerTube, id: String, itag: Int): String? {
        val res = tube.visionOsPlayer(id)
        val formats = (res["streamingData"] as? JsonObject)?.get("adaptiveFormats") as? JsonArray
            ?: return null.also { log("$id visionOS: no formats, ${res["playabilityStatus"]}") }
        return formats.mapNotNull { it as? JsonObject }
            .firstOrNull { it["itag"]?.jsonPrimitive?.content == itag.toString() }?.get("url")?.jsonPrimitive?.content
    }

    private fun newPipeLink(id: String, itag: Int): String? =
        StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id").audioStreams
            .firstOrNull { it.itag == itag && it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }?.content

    /** A refused [url] asked again as it was, after each pause: does a refusal pass? */
    private fun again(url: String, range: String): String =
        listOf(1_000L, 3_000L, 6_000L).joinToString("; ") { ms -> Thread.sleep(ms); "+${ms / 1000} s ${read(url, range, 65_536)}" }

    private fun describe(url: String): String {
        val u = url.toHttpUrl()
        return "c=${u.queryParameter("c")} clen=${u.queryParameter("clen")} pot=${u.queryParameter("pot") != null} " +
            "ratebypass=${u.queryParameter("ratebypass")} sabr=${u.queryParameter("sabr")}"
    }

    @Test fun aLinkReadAfterItsFirst320KbAndStraightThrough() {
        val repo = SettingsRepository(context, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val tube = InnerTube(http, { repo.current }, repo::setVisitorData)
        runBlocking { tube.post("browse", buildJsonObject { put("browseId", "FEmusic_home") }) }
        StreamResolver(context, http, repo, tube) // NewPipe.init
        for (id in songs) for (itag in listOf(251, 140)) for (way in listOf("visionOS", "NewPipe")) {
            fun link() = runCatching { if (way == "visionOS") visionOsLink(tube, id, itag) else newPipeLink(id, itag) }
                .onFailure { log("$id $way itag $itag: no link ($it)") }.getOrNull()
            // As after Load ahead: the first 320 KB, then the rest from there a few seconds later.
            link()?.let { url ->
                log("$id $way itag $itag ${describe(url)}")
                log("  prebuffer 0-327679: ${read(url, "0-327679", 327_680)}")
                Thread.sleep(3_000)
                val then = read(url, "327680-", 1_500_000)
                log("  then 327680-: $then")
                if ("HTTP 403" in then || "403" in then) log("  same link again: ${again(url, "327680-")}")
            }
            // A fresh link read straight through, past its first 1 MiB chunk.
            link()?.let { url ->
                val r = read(url, "0-", 1_500_000)
                log("  fresh link, straight 0-: $r")
                if ("403" in r) log("  same link again from 1048576: ${again(url, "1048576-")}")
            }
            // A fresh link asked first from 327680 (no earlier request on it).
            link()?.let { url ->
                val r = read(url, "327680-", 300_000)
                log("  fresh link, first ask 327680-: $r")
                if ("403" in r) log("  same link again: ${again(url, "327680-")}")
            }
        }
    }
}
