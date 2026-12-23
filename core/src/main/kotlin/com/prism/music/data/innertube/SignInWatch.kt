package com.prism.music.data.innertube

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether YouTube has ended the sign-in on its side (1.9.2, I430): Prism keeps the cookies of the sign-in as they were, so
 * one that YouTube has ended still looks signed in here, and only its answers tell. One odd answer is no proof: it takes
 * [NOES] of them in a row, to at least two kinds of request, over [OVER_MS]. A yes in between starts it over, and no
 * answer at all (no network, a fault at YouTube) counts for nothing. Nothing is signed out by this. ([now]: the clock, for tests.)
 */
class SignInWatch(var now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val _ended = MutableStateFlow<Int?>(null)
    /** The sign-in ([mark]) YouTube no longer takes, or null while there's no such proof. */
    val ended: StateFlow<Int?> = _ended.asStateFlow()

    private var of = 0
    private var noes = 0
    private var since = 0L
    private val asked = HashSet<String>()

    /** YouTube's word on a request ([what]) sent with the sign-in [mark]. True the moment it's sure to have ended. */
    @Synchronized
    fun heard(mark: Int, taken: Boolean, what: String): Boolean {
        if (taken || mark != of) {
            of = mark; noes = 0; asked.clear()
            if (taken || _ended.value != mark) _ended.value = null
        }
        if (taken) return false
        if (noes == 0) since = now()
        noes++
        asked += what
        if (_ended.value == mark || noes < NOES || asked.size < 2 || now() - since < OVER_MS) return false
        _ended.value = mark
        return true
    }

    companion object {
        internal const val NOES = 4
        internal const val OVER_MS = 60_000L

        /** Tells one sign-in from the next without holding anything of it. */
        fun mark(cookie: String): Int = cookie.hashCode()
    }
}
