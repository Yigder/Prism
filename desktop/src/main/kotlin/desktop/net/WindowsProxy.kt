package desktop.net

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.win32.StdCallLibrary
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * Windows' own proxy settings for every connection Prism makes (#867): a VPN or a company network may be the only way
 * out. Set as Java's default ([install]), which OkHttp, HttpURLConnection and Java's HttpClient ask; the settings are
 * read again for each new connection, so a change while Prism runs counts. Addresses on this computer or the listener's
 * own network never go through a proxy.
 *
 * A proxy typed into Windows is read here: Java's own reader skips it while "Automatically detect settings" is ticked
 * (Windows' default), and its bypass list knows no `*`. A setup script (PAC) or auto-detection alone is left to Java.
 */
class WindowsProxy(
    private val settings: () -> Settings? = ::readWindows,
    private val java: ProxySelector? = null,
) : ProxySelector() {
    /** The proxy box ("host:port" or "http=…;https=…;socks=…"), its exceptions, and a setup script's address. */
    data class Settings(val server: String? = null, val bypass: String? = null, val script: String? = null)

    override fun select(uri: URI?): List<Proxy> {
        requireNotNull(uri)
        val host = uri.host?.removeSurrounding("[", "]") ?: return DIRECT
        if (isLocal(host)) return DIRECT
        // A proxy given to Java itself (-Dhttps.proxyHost=…) wins, as it did before.
        if (EXPLICIT.any { !System.getProperty(it).isNullOrBlank() }) return java?.select(uri) ?: DIRECT
        val now = runCatching(settings).getOrNull()
        val socket = uri.scheme == "socket"
        val server = now?.server?.takeIf { it.isNotBlank() }
        val chosen = if (server != null && now.script == null) {
            if (bypassed(host, now.bypass)) DIRECT else listOf(parse(server, uri.scheme ?: "http"))
        } else if (socket) DIRECT // Java would offer a script's web proxy as SOCKS here.
        else java?.select(uri) ?: DIRECT
        for (p in chosen) (p.address() as? InetSocketAddress)?.let { proxyHosts.add(it.hostString.lowercase()) }
        return chosen
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        java?.connectFailed(uri, sa, ioe)
    }

    companion object {
        private val DIRECT = listOf(Proxy.NO_PROXY)
        private val EXPLICIT = listOf("http.proxyHost", "https.proxyHost", "socksProxyHost")
        private val proxyHosts = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        /** Once, before the first client is built (Java reads `useSystemProxies` when its own selector loads). */
        fun install() {
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
            System.setProperty("java.net.useSystemProxies", "true")
            val own = getDefault()
            if (own !is WindowsProxy) setDefault(WindowsProxy(java = own))
        }

        /** The web proxy for [url] as "http://host:port" (what FFmpeg takes), or null to connect directly. */
        fun httpProxyFor(url: String): String? = runCatching {
            val u = java.net.URL(url)
            val proxy = getDefault()?.select(URI(u.protocol, null, u.host, u.port, "/", null, null))?.firstOrNull()
            val at = proxy?.takeIf { it.type() == Proxy.Type.HTTP }?.address() as? InetSocketAddress
            at?.let { "http://${it.hostString}:${it.port}" }
        }.getOrNull()

        /** "localhost", a bare name, a `.local` name or a private address: told from the text, nothing looked up. */
        fun isLocal(host: String): Boolean {
            val h = host.trimEnd('.').lowercase()
            if (':' in h) {
                val a = runCatching { InetAddress.getByName(h.substringBefore('%')) }.getOrNull() ?: return false
                val first = a.address[0].toInt() and 0xFE
                return a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isAnyLocalAddress ||
                    a.isMulticastAddress || first == 0xFC
            }
            val parts = h.split('.').map { it.toIntOrNull() }
            if (parts.size == 4 && parts.all { it != null && it in 0..255 }) {
                val (a, b) = parts.map { it!! }
                return a == 0 || a == 10 || a == 127 || a >= 224 || (a == 169 && b == 254) || (a == 172 && b in 16..31) ||
                    (a == 192 && b == 168) || (a == 100 && b in 64..127) // Tailscale and other carrier-grade addresses
            }
            return '.' !in h || h.endsWith(".local") || h.endsWith(".localhost") || h.endsWith(".lan") || h.endsWith(".home.arpa")
        }

        /** Windows' exceptions: names with `*`, and `<local>` for names without a dot. */
        fun bypassed(host: String, list: String?): Boolean = list.orEmpty().split(';', ' ', '\n', '\r', '\t').any { raw ->
            val entry = raw.trim().substringAfter("://").lowercase()
            when {
                entry.isEmpty() -> false
                entry == "<local>" -> '.' !in host && ':' !in host
                else -> Regex(entry.split('*').joinToString(".*") { Regex.escape(it) }).matches(host.lowercase())
            }
        }

        /** [server]'s proxy for [scheme]; Windows' box holds one for all, or one per protocol. */
        fun parse(server: String, scheme: String): Proxy {
            val entries = server.split(';', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            val named = entries.filter { '=' in it }.associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
            val web = entries.firstOrNull { '=' !in it }
            val own = if (scheme == "socket") null else named[scheme] ?: web
            // SOCKS takes what has no web proxy; a plain socket only goes there when there's no web proxy at all.
            val socks = named["socks"].takeIf { own == null && (scheme != "socket" || (web == null && "http" !in named && "https" !in named)) }
            val text = (own ?: socks)?.substringAfter("://")?.trimEnd('/') ?: return Proxy.NO_PROXY
            val colon = text.lastIndexOf(':').takeIf { it > text.lastIndexOf(']') }
            val host = (colon?.let { text.substring(0, it) } ?: text).removeSurrounding("[", "]")
            val port = colon?.let { text.substring(it + 1).toIntOrNull() } ?: if (own == null) 1080 else 80
            if (host.isEmpty() || port !in 1..65535) return Proxy.NO_PROXY
            return Proxy(if (own == null) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))
        }

        /**
         * This client has its own rules for which addresses a name may have (podcasts refuse private ones): the
         * proxy's name, often a private one, is looked up as usual.
         */
        fun lookingUpTheProxy(client: OkHttpClient): OkHttpClient {
            val own = client.dns
            return client.newBuilder().dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    if (hostname.lowercase() in proxyHosts) Dns.SYSTEM.lookup(hostname) else own.lookup(hostname)
            }).build()
        }

        /** What Settings → Network → Proxy holds now; null when it can't be read. */
        fun readWindows(): Settings? {
            val config = IeProxy()
            if (!Holder.winHttp.WinHttpGetIEProxyConfigForCurrentUser(config)) return null
            fun take(p: Pointer?): String? = p?.getWideString(0).also { p?.let(Kernel32.INSTANCE::GlobalFree) }
            val script = take(config.script)
            val server = take(config.server)
            return Settings(server, take(config.bypass), script)
        }
    }

    @Structure.FieldOrder("autoDetect", "script", "server", "bypass")
    class IeProxy : Structure() {
        @JvmField var autoDetect = 0
        @JvmField var script: Pointer? = null
        @JvmField var server: Pointer? = null
        @JvmField var bypass: Pointer? = null
    }

    private interface WinHttp : StdCallLibrary {
        fun WinHttpGetIEProxyConfigForCurrentUser(config: IeProxy): Boolean
    }

    private object Holder {
        val winHttp: WinHttp = Native.load("winhttp", WinHttp::class.java)
    }
}
