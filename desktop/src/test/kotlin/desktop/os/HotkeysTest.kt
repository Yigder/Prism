package desktop.os

import desktop.data.DesktopSettings
import desktop.data.setHotkey
import desktop.data.setHotkeysOn
import desktop.test.TestSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue

/** 1.9.2, "Shortcuts anywhere": the combinations, their settings and the thread that holds them. Windows is a fake. */
class HotkeysTest {
    private val ctrlAltP = KeyCombo(KeyCombo.CTRL or KeyCombo.ALT, 0x50)
    private val ctrlAltN = KeyCombo(KeyCombo.CTRL or KeyCombo.ALT, 0x4E)

    /** Windows' side: what is registered now, and the combinations another program has. */
    private class Fake(val held: MutableMap<Int, KeyCombo> = ConcurrentHashMap(), val taken: Set<KeyCombo> = emptySet()) : HotkeyNative {
        val events = LinkedBlockingQueue<HotkeyEvent>()
        val threads = CopyOnWriteArrayList<String>()
        override fun prepare() {}
        override fun register(id: Int, modifiers: Int, key: Int): Int {
            threads += Thread.currentThread().name
            if (KeyCombo(modifiers, key) in taken) return 1409
            held[id] = KeyCombo(modifiers, key)
            return 0
        }
        override fun unregister(id: Int) {
            threads += Thread.currentThread().name
            held.remove(id)
        }
        override fun take(): HotkeyEvent = events.take()
        override fun wake() { events.put(HotkeyEvent.Wake) }
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!done()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test fun combinationsAreShownKeptAndReadBack() {
        assertEquals("Ctrl + Alt + P", ctrlAltP.shown())
        assertEquals("Ctrl + Alt + Shift + Win + →", KeyCombo(15, 0x27).shown())
        assertEquals("Shift + F5", KeyCombo(KeyCombo.SHIFT, 0x74).shown())
        assertEquals(ctrlAltP, KeyCombo.parse(ctrlAltP.stored()))
        for (bad in listOf(null, "", "3", "a:b", "0:80", "99:80", "3:999")) assertNull("$bad", KeyCombo.parse(bad))
        // Java's numbers where Windows' differ.
        assertEquals(0x2D, KeyCombo.windowsKey(155))
        assertEquals(0x2E, KeyCombo.windowsKey(127))
        assertEquals(0x50, KeyCombo.windowsKey(java.awt.event.KeyEvent.VK_P))
        assertEquals(0x70, KeyCombo.windowsKey(java.awt.event.KeyEvent.VK_F1))
        assertNull(KeyCombo.windowsKey(java.awt.event.KeyEvent.VK_ENTER))
    }

    @Test fun aBareKeyIsRefusedAndAnFKeyNeedsOneModifier() {
        assertEquals(HotkeyRefusal.NO_MODIFIER, KeyCombo(0, 0x50).refusal())
        assertEquals("Shift types capitals", HotkeyRefusal.NO_MODIFIER, KeyCombo(KeyCombo.SHIFT, 0x50).refusal())
        assertEquals(HotkeyRefusal.F_NO_MODIFIER, KeyCombo(0, 0x74).refusal())
        for (m in listOf(KeyCombo.CTRL, KeyCombo.ALT, KeyCombo.WIN)) assertNull(KeyCombo(m, 0x50).refusal())
        assertNull(KeyCombo(KeyCombo.SHIFT, 0x74).refusal())
        assertEquals(HotkeyRefusal.KEY, KeyCombo(KeyCombo.CTRL, 0x0D).refusal())
    }

    @Test fun savedLoadedNeverTwiceAndOnlyHeldWithTheSwitchOn() {
        val dir = TestSettings.newDir()
        val repo = DesktopSettings.open(dir)
        fun now() = repo.prefsNow.value
        fun soon(what: String, done: () -> Boolean) = until(what, done)
        assertEquals("off as Prism comes", emptyMap<HotkeyAction, KeyCombo>(), DesktopSettings.hotkeysToHold(now()))
        repo.setHotkey(HotkeyAction.PLAY_PAUSE, ctrlAltP)
        repo.setHotkey(HotkeyAction.NEXT, ctrlAltP)
        repo.setHotkey(HotkeyAction.PREVIOUS, KeyCombo(0, 0x50))
        repo.setHotkey(HotkeyAction.LIKE, ctrlAltN)
        soon("saved") { HotkeyAction.LIKE in DesktopSettings.hotkeys(now()) }
        assertEquals(mapOf(HotkeyAction.PLAY_PAUSE to ctrlAltP, HotkeyAction.LIKE to ctrlAltN), DesktopSettings.hotkeys(now()))
        assertTrue(DesktopSettings.hotkeysToHold(now()).isEmpty())
        repo.setHotkeysOn(true)
        soon("on") { DesktopSettings.hotkeysToHold(now()).size == 2 }
        repo.setHotkey(HotkeyAction.LIKE, null)
        soon("cleared") { HotkeyAction.LIKE !in DesktopSettings.hotkeys(now()) }
    }

    @Test fun nothingSetMeansNoThread() {
        var made = 0
        val service = HotkeyService({ made++; Fake() }, report = {}) {}
        service.apply(emptyMap())
        assertNull(service.thread)
        assertEquals(0, made)
        service.close()
    }

    @Test fun registersOnItsOwnThreadTellsOfTakenKeysAndLetsEverythingGo() {
        val fake = Fake(taken = setOf(ctrlAltN))
        var problems = emptyMap<HotkeyAction, HotkeyProblem>()
        val pressed = CopyOnWriteArrayList<HotkeyAction>()
        val service = HotkeyService({ fake }, report = { problems = it }, log = {}) { pressed += it }
        val both = mapOf(HotkeyAction.PLAY_PAUSE to ctrlAltP, HotkeyAction.NEXT to ctrlAltN)
        service.apply(both)
        until("registered") { problems.isNotEmpty() }
        assertEquals(mapOf(HotkeyAction.NEXT to HotkeyProblem.TAKEN), problems)
        assertEquals("the other still works", mapOf(HotkeyAction.PLAY_PAUSE.id to ctrlAltP), fake.held.toMap())
        fake.events.put(HotkeyEvent.Pressed(HotkeyAction.NEXT.id))
        fake.events.put(HotkeyEvent.Pressed(HotkeyAction.PLAY_PAUSE.id))
        until("pressed") { pressed.isNotEmpty() }
        assertEquals(listOf(HotkeyAction.PLAY_PAUSE), pressed.toList())
        // A row's dialog is open: let go, the thread stays.
        val thread = service.thread!!
        service.apply(both, paused = true)
        until("let go") { fake.held.isEmpty() }
        assertTrue(thread.isAlive)
        service.apply(both)
        until("held again") { fake.held.isNotEmpty() }
        // Switched off.
        service.apply(emptyMap())
        until("thread gone") { !thread.isAlive }
        assertTrue(fake.held.isEmpty())
        assertTrue(problems.isEmpty())
        assertTrue("all on the shortcuts' thread", fake.threads.all { it == thread.name })
        service.close()
    }

    @Test fun quitUnregisters() {
        val fake = Fake()
        val service = HotkeyService({ fake }, report = {}) {}
        service.apply(mapOf(HotkeyAction.PLAY_PAUSE to ctrlAltP))
        until("registered") { fake.held.isNotEmpty() }
        val thread = service.thread!!
        service.close()
        assertTrue(fake.held.isEmpty())
        assertFalse(thread.isAlive)
        service.apply(mapOf(HotkeyAction.PLAY_PAUSE to ctrlAltP))
        assertNull("nothing after quit", service.thread)
    }

    @Test fun aFailureInWindowsIsOnlyLogged() {
        val logged = CopyOnWriteArrayList<String>()
        val service = HotkeyService({ throw UnsatisfiedLinkError("no user32") }, report = {}, log = { logged += it }) {}
        service.apply(mapOf(HotkeyAction.PLAY_PAUSE to ctrlAltP))
        assertEquals(1, logged.size)
        service.close()
    }
}
