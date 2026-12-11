package com.prism.desktop

import java.awt.AWTException
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import javax.imageio.ImageIO

/** Window-owned Windows notification-area controls. Called on the Compose/AWT event thread. */
internal class DesktopTray(
    private val playback: DesktopPlayerConnection,
    private val show: () -> Unit,
    private val quit: () -> Unit,
) : AutoCloseable {
    private var installed: TrayIcon? = null
    private lateinit var toggle: MenuItem
    private lateinit var previous: MenuItem
    private lateinit var next: MenuItem

    fun install(): Boolean {
        if (!SystemTray.isSupported()) return false
        val icon = javaClass.getResourceAsStream("/tray/prism_glass_icon_dark_legacy.png")
            ?.use { ImageIO.read(it) } ?: return false
        val menu = PopupMenu()
        fun item(label: String, action: () -> Unit) = MenuItem(label).also {
            it.addActionListener { action() }
            menu.add(it)
        }
        item("Open Prism Glass", show)
        menu.addSeparator()
        previous = item("Previous") { playback.previous() }
        toggle = item("Play") { playback.toggle() }
        next = item("Next") { playback.next() }
        menu.addSeparator()
        item("Quit Prism Glass", quit)
        val trayIcon = TrayIcon(icon, "Prism Glass", menu).apply {
            isImageAutoSize = true
            addActionListener { show() }
        }
        try {
            SystemTray.getSystemTray().add(trayIcon)
        } catch (_: AWTException) {
            return false
        }
        installed = trayIcon
        return true
    }

    fun update(title: String, artist: String, playing: Boolean, hasTrack: Boolean) {
        val icon = installed ?: return
        val tooltip = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Prism Glass" }
        if (icon.toolTip != tooltip) icon.toolTip = tooltip
        val label = if (playing) "Pause" else "Play"
        if (toggle.label != label) toggle.label = label
        if (toggle.isEnabled != hasTrack) {
            listOf(previous, toggle, next).forEach { it.isEnabled = hasTrack }
        }
    }

    override fun close() {
        installed?.let { SystemTray.getSystemTray().remove(it) }
        installed = null
    }
}
