package com.prism.music

import java.io.IOException
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import coil3.intercept.Interceptor
import coil3.asImage
import coil3.SingletonImageLoader
import coil3.ImageLoader
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.db.SongEntity
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.Song
import com.prism.music.widget.PrismWidget
import com.prism.music.widget.WidgetActionReceiver
import com.prism.music.widget.WidgetStyle
import com.prism.music.widget.Widgets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** The widgets just after Prism's process starts, before anything has played. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetStateTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = ApplicationProvider.getApplicationContext<PrismApp>().container

    /** As in a new process: the widgets' own state is kept in the object. */
    @Before fun fresh() {
        listOf("state", "art", "artLoad", "shown").forEach { set(it, null) }
    }

    private fun field(name: String) = Widgets::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun set(name: String, value: Any?) = field(name).set(Widgets, value)

    private fun last(song: Song) =
        context.getSharedPreferences("widget_state", Context.MODE_PRIVATE).edit()
            .putString("song", InnerTube.json.encodeToString(Song.serializer(), song)).commit()

    private fun likedRow(song: Song) = runBlocking {
        c.db.songs().upsert(SongEntity(song.id, song.title, "Made-up Artist", null, null, null, 200, null, liked = true, likedAt = 5))
    }

    private fun heart(): Int {
        val view = runBlocking { Widgets.preview(context, WidgetStyle.PRISM, com.prism.music.widget.WidgetOptions()) }.apply(context, FrameLayout(context))
        return shadowOf(view.findViewById<ImageView>(R.id.widget_like).drawable).createdFromResId
    }

    private fun tapHeart() = WidgetActionReceiver().onReceive(context, Intent(Widgets.ACTION_LIKE))

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test fun theHeartIsFilledForALikedSongAndATapUnlikesIt() {
        val song = Song("vid_widgetheart", "Made-up Heart")
        last(song)
        val empty = heart()
        likedRow(song)
        assertTrue("the heart shows the like", heart() != empty)
        tapHeart()
        waitFor("unliked") { runBlocking { c.db.songs().get(song.id)?.liked == false } }
    }

    @Test fun aWidgetPlacedWhileASongPlaysShowsIt() {
        val song = Song("vid_widgetlater", "Made-up Later")
        // Said by the service before any widget is on the home screen.
        Widgets.update(context, song, true, false, 0L, 200_000L)
        assertEquals(song.id, Widgets.lastSong(context)?.id)
        val view = runBlocking { Widgets.preview(context, WidgetStyle.PRISM, com.prism.music.widget.WidgetOptions()) }.apply(context, FrameLayout(context))
        assertEquals("Made-up Later", view.findViewById<android.widget.TextView>(R.id.widget_title).text.toString())
    }

    @Test fun aFeedEpisodesHeartDoesNothing() {
        val episode = Song(Song.RSS_PREFIX + "made-up", "Made-up Episode")
        last(episode)
        // A widget on screen, so a change would be kept in its state.
        shadowOf(AppWidgetManager.getInstance(context)).createWidget(PrismWidget::class.java, R.layout.widget_prism)
        shadowOf(Looper.getMainLooper()).idle()
        tapHeart()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("nothing was drawn for the tap", field("state").get(Widgets))
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Test fun aCoverThatFailedToLoadIsTriedAgain() {
        var reachable = false
        val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components {
            add(Interceptor { chain ->
                if (reachable) SuccessResult(cover.asImage(), chain.request) else ErrorResult(null, chain.request, IOException("made up"))
            })
        }.build())
        try {
            last(Song("vid_widgetcover", "Made-up Cover", thumbnail = "https://example.invalid/cover.png"))
            shadowOf(AppWidgetManager.getInstance(context)).createWidget(PrismWidget::class.java, R.layout.widget_prism)
            fun draw() {
                Widgets.refresh(context)
                val job = field("job").get(Widgets) as kotlinx.coroutines.Job
                waitFor("drawn") { job.isCompleted }
            }
            draw()
            assertNull("no cover yet", field("art").get(Widgets))
            reachable = true
            draw()
            assertNotNull("the cover loads now", field("art").get(Widgets))
        } finally {
            SingletonImageLoader.reset()
        }
    }

    /** connectb-C4: one widget placed, one look's pictures; the 15-second tick sends the progress bar and nothing else. */
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Test fun onlyWhatChangedIsDrawnAgain() {
        val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components {
            add(Interceptor { chain -> SuccessResult(cover.asImage(), chain.request) })
        }.build())
        try {
            val manager = shadowOf(AppWidgetManager.getInstance(context))
            val id = manager.createWidget(PrismWidget::class.java, R.layout.widget_prism)
            val song = Song("vid_widgettick", "Made-up Tick", thumbnail = "https://example.invalid/tick.png")
            fun job() = field("job").get(Widgets) as kotlinx.coroutines.Job
            fun send(positionMs: Long) = Widgets.update(context, song, true, false, positionMs, 200_000L)
            send(0L)
            waitFor("drawn") { job().isCompleted && field("shown").get(Widgets) != null }
            val art = field("art").get(Widgets)!!
            val squares = art.javaClass.getDeclaredField("square").apply { isAccessible = true }.get(art) as Map<*, *>
            assertEquals(setOf(WidgetStyle.PRISM), squares.keys)
            val full = job()
            send(0L)
            send(100_000L)
            assertTrue("drawn in full again", job() === full)
            // Robolectric takes no partial update: what was noted as sent, and what it does to the widget.
            val sent = field("shown").get(Widgets)!!
            assertEquals(500, sent.javaClass.getDeclaredField("progress").apply { isAccessible = true }.get(sent))
            val view = manager.getViewFor(id)
            Widgets.progressViews(context, WidgetStyle.PRISM, 500).reapply(context, view)
            assertEquals(500, view.findViewById<android.widget.ProgressBar>(R.id.widget_progress).progress)
            Widgets.update(context, song, false, false, 100_000L, 200_000L)
            assertTrue("a pause draws the button", job() !== full)
            waitFor("drawn") { job().isCompleted }
        } finally {
            SingletonImageLoader.reset()
        }
    }
}
