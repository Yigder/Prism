package desktop.app

/** Which system Prism runs on, asked in one place by the parts that only one of them has. */
internal object Os {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")
    val isLinux: Boolean = System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)

    /**
     * Whether there's a tray to keep playing in and to show notifications from. Windows has one; many Linux desktops
     * (GNOME among them) don't. Elsewhere than Linux it isn't asked: a check without a screen counts as having one.
     */
    val trayWorks: Boolean by lazy { trayWorks(isLinux) { java.awt.SystemTray.isSupported() } }

    fun trayWorks(linux: Boolean, supported: () -> Boolean): Boolean = !linux || runCatching(supported).getOrDefault(false)
}
