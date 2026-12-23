package com.prism.music.data

import android.content.SharedPreferences
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.SignInWatch
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.AudioDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * How the YouTube Music sign-in last ended (1.9.2, I430: a listener found out on their own that they were signed out).
 * When it wasn't their doing, Home says so once ([card]) until they sign in again or put it away; the playback log has
 * why, also when it's turned on afterwards ([lastText]). Kept in [PREFS], which no backup takes: it's this phone's.
 */
class SignInEnd(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    /** [text]: for the log. [onHome]: not the listener's doing, so Home says it. */
    enum class Why(val text: String, val onHome: Boolean) {
        YOUTUBE("YouTube no longer takes it", true),
        RESTORED("this copy of Prism came from another install (Android's backup, or copied from another phone)", true),
        /** (The set-up shows again then, and asks for the sign-in itself.) */
        DAMAGED("the settings file was damaged", false),
        LISTENER("signed out in Prism", false),
    }

    private val _card = MutableStateFlow(whyOf(CARD))
    /** What Home still has to say, or null. */
    val card: StateFlow<Why?> = _card.asStateFlow()

    /** The sign-in [mark] ([SignInWatch.mark]) ended. Each one is only said once: put away, it stays away. */
    @Synchronized
    fun ended(why: Why, mark: Int) {
        if (why == Why.YOUTUBE && prefs.contains(MARK) && prefs.getInt(MARK, 0) == mark) return
        prefs.edit().putString(LAST, why.name).putLong(AT, now()).putInt(MARK, mark).apply()
        show(why.takeIf { it.onHome })
        // (YouTube's no is in the log already, from where it was heard.)
        if (why != Why.YOUTUBE) AudioDiagnostics.log("account", "sign-in ended: ${why.text}")
    }

    @Synchronized fun dismiss() = show(null)

    /** The sign-in in use now, or null signed out: a new one, or signing out oneself, leaves nothing to say. */
    @Synchronized
    fun signInIs(mark: Int?) {
        val why = _card.value ?: return
        if (if (mark == null) why == Why.YOUTUBE else mark != prefs.getInt(MARK, 0)) show(null)
    }

    /** YouTube takes the sign-in after all. */
    @Synchronized
    fun taken() {
        if (whyOf(LAST) == Why.YOUTUBE && prefs.contains(MARK)) { prefs.edit().remove(MARK).apply(); if (_card.value == Why.YOUTUBE) show(null) }
    }

    /** For the log's header: "sign-in last ended 5 h ago: …", or empty. */
    val lastText: String get() = whyOf(LAST)?.let { "; sign-in last ended ${((now() - prefs.getLong(AT, 0)) / 3_600_000L).coerceAtLeast(0)} h ago: ${it.text}" } ?: ""

    /** Keeps up with YouTube's word on the sign-in, and with signing in and out. */
    fun follow(scope: CoroutineScope, youTube: InnerTube, settings: StateFlow<AppSettings>) {
        scope.launch { youTube.signInWatch.ended.collect { mark -> if (mark != null) ended(Why.YOUTUBE, mark) } }
        scope.launch { youTube.seen.collect { if (it?.of(settings.value)?.signedIn == true) taken() } }
        scope.launch { settings.map { s -> if (s.isLoggedIn) SignInWatch.mark(s.cookie) else null }.distinctUntilChanged().collect { signInIs(it) } }
    }

    private fun show(why: Why?) {
        _card.value = why
        prefs.edit().putString(CARD, why?.name).apply()
    }

    private fun whyOf(key: String): Why? = prefs.getString(key, null)?.let { n -> Why.entries.firstOrNull { it.name == n } }

    companion object {
        const val PREFS = "sign_in_end"
        private const val LAST = "last"
        private const val AT = "at"
        private const val MARK = "mark"
        private const val CARD = "card"

        /**
         * Signed in again over a sign-in that had ended: whether what's here of the account ([was]: its data sync id) may be
         * another's than the new one's ([now]; null when YouTube didn't say).
         */
        fun otherAccount(was: String, now: String?): Boolean = now.isNullOrBlank() || now != was
    }
}
