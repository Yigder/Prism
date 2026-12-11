package com.prism.music.data.stream
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

/** Bridges NewPipeExtractor's HTTP needs to OkHttp. */
class NewPipeDownloader(private val client: OkHttpClient, private val ipv4Client: OkHttpClient? = null) : Downloader() {
    companion object {
        /** NewPipe asks on the caller's thread: while [ipv4Only] runs [block], its requests go out over IPv4 only (#408). */
        private val ipv4 = ThreadLocal<Boolean>()

        fun <T> ipv4Only(on: Boolean, block: () -> T): T {
            if (!on) return block()
            ipv4.set(true)
            try { return block() } finally { ipv4.remove() }
        }
    }

    override fun execute(request: Request): NpResponse {
        val client = ipv4Client?.takeIf { ipv4.get() == true } ?: client
        val data = request.dataToSend()
        val body = when {
            data != null -> data.toRequestBody()
            request.httpMethod() == "POST" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .method(request.httpMethod(), body)
            .header("User-Agent", DESKTOP_UA)
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        client.newCall(builder.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("reCaptcha challenge requested", request.url())
            return NpResponse(r.code, r.message, r.headers.toMultimap(), r.body.string(), r.request.url.toString())
        }
    }
}