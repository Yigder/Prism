package com.prism.music.data

import com.prism.music.R
import com.prism.music.tr
import com.prism.music.core.CoreStrings
import com.prism.music.core.CoreText
import com.prism.music.data.innertube.InnerTubeException
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.stream.StreamException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException

/**
 * [read], or [fallback] when it fails, for a read of the phone's own data on a scope with nothing to catch it: the
 * playback service's, or a page's produceState, where a failure (#103's CursorWindow, on a low-memory phone) closes Prism.
 * A cancelled coroutine stays cancelled.
 */
inline fun <T> readOrElse(what: String, fallback: T, read: () -> T): T = try {
    read()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    android.util.Log.w("PrismRead", "couldn't read $what", e)
    fallback
}

/**
 * What to tell the listener when something failed: plain words for connection trouble (instead of
 * `Unable to resolve host "music.youtube.com"…`), Prism's and YouTube's own messages otherwise.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun Throwable.friendlyMessage(fallback: String = tr(R.string.something_went_wrong)): String {
    val chain = generateSequence(this) { it.cause }.take(8).toList()
    val code = chain.firstNotNullOfOrNull { (it as? InnerTubeException)?.code?.takeIf { c -> c > 0 } }
    // Media3's own watchdog words ("Player stuck playing with no progress for 10000 ms") aren't for the listener.
    val stuck = chain.firstNotNullOfOrNull { it as? androidx.media3.common.util.StuckPlayerException }
    return when {
        // Coroutine cancellations ("rememberCoroutineScope left the composition", "Job was cancelled") are internal.
        chain.any { it is kotlinx.coroutines.CancellationException } -> fallback
        stuck?.stuckType == androidx.media3.common.util.StuckPlayerException.STUCK_PLAYING_NO_PROGRESS -> tr(R.string.sound_output_not_responding)
        stuck != null -> fallback
        chain.any { it is OfflineModeException } -> tr(R.string.offline_mode_on_hint)
        chain.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException } ->
            tr(R.string.you_re_offline_check_your_connection)
        chain.any { it is SocketTimeoutException } -> tr(R.string.prism_music_took_too_long_to)
        chain.any { it is SSLException } -> tr(R.string.couldn_t_connect_securely_on_public)
        chain.any { it is YouTubeRefusedException } -> tr(R.string.youtube_is_refusing_connection)
        code == 429 -> tr(R.string.youtube_is_limiting_requests_right_now)
        code != null && code >= 500 -> tr(R.string.prism_music_is_having_trouble_right)
        else -> unplayableVideo(chain) ?: chain.firstOrNull { it is StreamException || it is InnerTubeException }?.message?.takeIf { it.isNotBlank() }
            ?: chain.mapNotNull { it.message }.firstOrNull(::readable)
            ?: fallback
    }
}

/**
 * Why YouTube won't play a video, in Prism's own words (1.9.2): the lookup passes on NewPipe's or YouTube's ("Got error
 * UNPLAYABLE: …"). Read from their English and NewPipe's own kinds; null leaves the message as it is (Prism's own, a
 * passing refusal, or YouTube's in another language).
 */
private fun unplayableVideo(chain: List<Throwable>): String? {
    if (chain.none { it is StreamException || it is ContentNotAvailableException }) return null
    // Signed out and age-restricted: Prism's words already say what to do.
    if (chain.any { it.message == CoreStrings.text(CoreText.SIGN_IN_TO_PLAY_AGE_RESTRICTED) }) return null
    val said = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
    // "This content isn't available, try again later" and "confirm you're not a bot" are YouTube limiting requests, not the video.
    if (said.contains("try again") || said.contains("not a bot")) return null
    return when {
        chain.any { it is PrivateContentException } || PRIVATE.containsMatchIn(said) -> tr(R.string.video_is_private)
        chain.any { it is GeographicRestrictionException } || COUNTRY.containsMatchIn(said) -> tr(R.string.video_not_in_your_country)
        chain.any { it is AgeRestrictedContentException } || AGE.containsMatchIn(said) -> tr(R.string.video_is_age_restricted)
        REMOVED.containsMatchIn(said) -> tr(R.string.video_was_removed)
        GONE.containsMatchIn(said) -> tr(R.string.video_is_not_available)
        else -> null
    }
}

// What YouTube and NewPipe say, in lower case: matched against, never shown.
private val PRIVATE = Regex("private video|video is private|is a private")
private val COUNTRY = Regex("in your country|in client's country")
private val AGE = Regex("age.restrict|confirm your age")
private val REMOVED = Regex("video (has been|was) (removed|deleted)|has been terminated|no longer available")
private val GONE = Regex("video (is )?(unavailable|not available|isn't available)|got error [a-z_]+:")

/** A message a person can read: not a class name, stack detail or a wall of text. */
private fun readable(m: String): Boolean =
    m.isNotBlank() && m.length <= 160 && !m.contains("Exception") && !m.startsWith("java.") && m != "Source error"
