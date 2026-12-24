package desktop.os

import com.prism.music.R
import com.prism.music.tr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThumbBarTest {
    /** Windows for one window: events are delivered by [run], as its message loop would. */
    private class Fake(var taskbarButton: Boolean = true, var broken: Boolean = false) : ThumbNative {
        val calls = mutableListOf<String>()
        private var on: (ThumbEvent) -> Unit = {}
        private var wakes = 0
        private var there = false

        override fun listen(on: (ThumbEvent) -> Unit) { this.on = on }
        override fun wake() { wakes++ }
        override fun add(buttons: List<ThumbState>): Boolean {
            if (broken) error("no COM")
            val ok = taskbarButton && !there
            if (ok) there = true
            calls += "add:${buttons.joinToString { it.glyph.name }}:$ok"
            return ok
        }
        override fun update(buttons: List<ThumbState>): Boolean {
            calls += "update:${buttons.joinToString { it.glyph.name }}:$there"
            return there
        }
        override fun release() { calls += "release" }

        fun send(event: ThumbEvent) { on(event); run() }
        fun run() { while (wakes > 0) { wakes--; on(ThumbEvent.Wake) } }
        fun take() = calls.toList().also { calls.clear() }
        /** Explorer restarted: the taskbar button is a new one. */
        fun forget() { there = false }
    }

    private val icon = ThumbIcon(1, intArrayOf(0))
    private fun buttons(playing: Boolean) = thumbButtons(playing) { icon }

    @Test
    fun theButtonsAndTheirWords() {
        val paused = buttons(false)
        assertEquals(listOf(ThumbButton.PREVIOUS, ThumbButton.PLAY_PAUSE, ThumbButton.NEXT), paused.map { it.button })
        assertEquals(listOf(ThumbGlyph.PREVIOUS, ThumbGlyph.PLAY, ThumbGlyph.NEXT), paused.map { it.glyph })
        assertEquals(listOf(tr(R.string.widget_previous), tr(R.string.widget_play), tr(R.string.widget_next)), paused.map { it.tip })
        val playing = buttons(true)[1]
        assertEquals(ThumbGlyph.PAUSE, playing.glyph)
        assertEquals(tr(R.string.widget_pause), playing.tip)
    }

    @Test
    fun messagesAreRead() {
        val click = (THBN_CLICKED.toLong() shl 16) or ThumbButton.NEXT.id.toLong()
        assertEquals(ThumbEvent.Click(ThumbButton.NEXT), thumbEvent(WM_COMMAND, click, 0xC001, 0xC002))
        assertNull(thumbEvent(WM_COMMAND, ThumbButton.NEXT.id.toLong(), 0xC001, 0xC002))
        assertNull(thumbEvent(WM_COMMAND, (THBN_CLICKED.toLong() shl 16) or 99, 0xC001, 0xC002))
        assertEquals(ThumbEvent.ButtonCreated, thumbEvent(0xC001, 0, 0xC001, 0xC002))
        assertEquals(ThumbEvent.Wake, thumbEvent(0xC002, 0, 0xC001, 0xC002))
        assertEquals(ThumbEvent.Gone, thumbEvent(WM_NCDESTROY, 0, 0xC001, 0xC002))
        assertNull(thumbEvent(0x0200, 0, 0xC001, 0xC002))
    }

    @Test
    fun addedOnceThenUpdatedAndAddedAgainForANewTaskbarButton() {
        val fake = Fake()
        val bar = ThumbBar(fake) {}
        bar.show(buttons(false)); fake.run()
        bar.show(buttons(true)); fake.run()
        assertEquals(listOf("add:PREVIOUS, PLAY, NEXT:true", "update:PREVIOUS, PAUSE, NEXT:true"), fake.take())
        fake.forget()
        fake.send(ThumbEvent.ButtonCreated)
        assertEquals(listOf("add:PREVIOUS, PAUSE, NEXT:true"), fake.take())
    }

    @Test
    fun waitsForTheTaskbarButton() {
        val fake = Fake(taskbarButton = false)
        val said = mutableListOf<String>()
        val bar = ThumbBar(fake, said::add) {}
        bar.show(buttons(false)); fake.run()
        assertEquals(emptyList<String>(), said)
        fake.take()
        fake.taskbarButton = true
        fake.send(ThumbEvent.ButtonCreated)
        assertEquals(listOf("add:PREVIOUS, PLAY, NEXT:true"), fake.take())
    }

    @Test
    fun aNewWindowGetsItsOwnAndTheOldOneLetsGo() {
        val first = Fake()
        val clicks = mutableListOf<ThumbButton>()
        val old = ThumbBar(first) { clicks += it }
        old.show(buttons(true)); first.run(); first.take()
        old.close(); first.run()
        assertEquals(listOf("release"), first.take())
        first.send(ThumbEvent.Click(ThumbButton.NEXT))
        first.send(ThumbEvent.Gone)
        assertEquals(emptyList<String>(), first.take())

        val second = Fake()
        val new = ThumbBar(second) { clicks += it }
        new.show(buttons(true)); second.run()
        second.send(ThumbEvent.Click(ThumbButton.PREVIOUS))
        assertEquals(listOf("add:PREVIOUS, PAUSE, NEXT:true"), second.take())
        assertEquals(listOf(ThumbButton.PREVIOUS), clicks)
        second.send(ThumbEvent.Gone)
        assertEquals(listOf("release"), second.take())
    }

    @Test
    fun aFailureIsSaidOnceAndNothingBreaks() {
        val fake = Fake(broken = true)
        val said = mutableListOf<String>()
        val clicks = mutableListOf<ThumbButton>()
        val bar = ThumbBar(fake, said::add) { clicks += it; error("player") }
        bar.show(buttons(false)); fake.run()
        bar.show(buttons(true)); fake.run()
        assertEquals(1, said.size)
        fake.send(ThumbEvent.Click(ThumbButton.PLAY_PAUSE))
        assertEquals(listOf(ThumbButton.PLAY_PAUSE), clicks)
        assertEquals(2, said.size)
        bar.close(); fake.run()
        assertEquals(listOf("release"), fake.take())
    }
}
