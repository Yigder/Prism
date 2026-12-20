package com.prism.music.data

import android.content.Context
import com.prism.music.R
import com.prism.music.connect.Lan
import com.prism.music.tr
import okhttp3.Response
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Thrown at the network layer when Offline mode is on and a client tries to reach an internet address.
 * Extends [UnknownHostException] so playback retries ([com.prism.music.playback.networkFailure]) and error screens
 * treat it as an offline connection failure without extra special cases.
 */
class OfflineModeException(message: String = "Offline mode is on") : UnknownHostException(message)

/**
 * Network-level enforcement for Offline mode (N3).
 *
 * When [active] is true, [Interceptor] blocks every outbound request except addresses on the home network
 * ([isHomeHost]: loopback, RFC 1918, link-local, IPv6 ULA, `localhost`, and `.local` mDNS names), without ever
 * triggering a DNS lookup for internet hostnames.
 */
object OfflineMode {
    private const val PREFS = "offline_mode"
    private const val KEY = "on"

    /** Process-wide mirror of Offline mode for clients that live outside a single container (Coil, RssGuard, WebViews). */
    @Volatile var active: Boolean = false

    /** Synchronous read for cold start, before DataStore finishes its first read. */
    fun saved(context: Context): Boolean = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }.getOrDefault(false)

    /** Synchronous write kept in step with DataStore so a restart with Offline mode on leaks nothing at startup. */
    fun save(context: Context, on: Boolean) {
        active = on
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply() }
    }

    /** Plain-word offline message: names Offline mode and where to turn it off when the switch is on. */
    fun message(offlineMode: Boolean): String =
        if (offlineMode) tr(R.string.offline_mode_on_hint) else tr(R.string.you_re_offline_check_your_connection)

    /**
     * Whether [host] names a device on the home network (casting, paired sync, web remote, Listen Together).
     * Never resolves hostnames through DNS: only `localhost`, `.local` names, and IP literals passing [Lan.isLocal].
     */
    fun isHomeHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase()
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".local")) return true
        if (!isIpLiteral(h)) return false
        return runCatching { Lan.isLocal(InetAddress.getByName(h)) }.getOrDefault(false)
    }

    /** True only for syntactically valid IPv4 or IPv6 literals so [InetAddress.getByName] never queries DNS. */
    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) {
            val addr = host.substringBefore('%')
            return addr.isNotEmpty() && addr.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' }
        }
        val parts = host.split('.')
        return parts.size == 4 && parts.all { p -> p.length in 1..3 && p.all { it in '0'..'9' } && p.toIntOrNull() in 0..255 }
    }

    /** OkHttp interceptor placed first on every client; blocks internet hosts while allowing home-network traffic. */
    class Interceptor(private val isOffline: () -> Boolean = { active }) : okhttp3.Interceptor {
        override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
            val request = chain.request()
            if (isOffline() && !isHomeHost(request.url.host)) throw OfflineModeException()
            return chain.proceed(request)
        }
    }
}
