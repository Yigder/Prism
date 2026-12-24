package com.prism.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.prism.music.connect.LogDoor
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.AudioDiagnostics
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.tv.TAG_SEND_LOG
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvLogDoors
import com.prism.music.ui.tv.TvNav
import com.prism.music.ui.tv.TvRoute
import com.prism.music.ui.tv.TvSendLogPage
import com.prism.music.ui.tv.TvSettingAction
import com.prism.music.ui.tv.TvTheme
import com.prism.music.ui.tv.tvLogRows
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * #869: the TV's "Keep a playback log" (the phone's stored switch) and "Send to your phone": the page's file is the
 * phone's, and its door is open only while the page is. A picture of the page goes into build/tv4/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class TvSendLogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val settings get() = app.container.settings

    private var door: LogDoor? = null
    private var file: ByteArray? = null
    private var shown by mutableStateOf(true)

    @Before fun setUp() = runBlocking { settings.editNow { it.clear() } }

    @After fun tearDown() {
        door?.close()
        AudioDiagnostics.setEnabled(false) { "" }
        runBlocking { settings.editNow { it.clear() } }
    }

    private fun stored(what: (AppSettings) -> Boolean) = runBlocking { withTimeout(5_000) { settings.stored.first(what) } }

    @Test fun theSwitchIsThePhonesAndSendingIsOfferedWhileThereIsSomethingToSend() {
        var sent = 0
        fun rows(crash: Boolean = false) = tvLogRows(settings.current, settings, crash) { sent++ }
        val off = rows()
        assertEquals(listOf("Keep a playback log"), off.map { it.setting.title })
        assertEquals("off as it comes", false, off[0].setting.on)
        assertNotNull(off[0].setting.info)
        assertEquals("a kept crash can be sent with the log off", listOf("Keep a playback log", "Send to your phone"), rows(crash = true).map { it.setting.title })
        (off[0].action as TvSettingAction.Flip).set(true)
        assertTrue("the phone's stored setting", stored { it.audioDiagnostics }.audioDiagnostics)
        compose.waitUntil(5_000) { settings.current.audioDiagnostics }
        val on = rows()
        assertEquals(true, on[0].setting.on)
        assertEquals("Send to your phone", on[1].setting.title)
        (on[1].action as TvSettingAction.Run).run()
        assertEquals(1, sent)
    }

    /** The page, its door on loopback (a test has no home network). */
    private fun page(network: Boolean = true) {
        val doors = TvLogDoors { bytes, name, onEnd ->
            file = bytes
            if (!network) null else LogDoor.open("127.0.0.1", bytes, name, allowed = { true }, onEnd = onEnd).also { door = it }
        }
        // Its own: the default one is shared by every test of the run, and would hold another page's focus.
        val memory = TvFocusMemory()
        val nav = TvNav(mutableStateListOf<TvRoute>(), memory) { "section" }
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides app.container, com.prism.music.ui.tv.LocalTvFocusMemory provides memory) {
                TvTheme(AppSettings()) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF060609))) { if (shown) TvSendLogPage(nav, doors) }
                }
            }
        }
    }

    private fun says(words: Int) = compose.waitUntil(30_000) {
        compose.onAllNodes(hasTestTag("$TAG_SEND_LOG/state") and hasText(app.getString(words)), useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()
    }

    private fun qrShown() = compose.onAllNodes(hasTestTag("$TAG_SEND_LOG/qr"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun portOpen(d: LogDoor) = URI(d.url).let { u -> runCatching { Socket().use { it.connect(InetSocketAddress(u.host, u.port), 500) } }.isSuccess }

    private fun closed(d: LogDoor) = compose.waitUntil(10_000) { !portOpen(d) }

    @Test fun thePhoneGetsThePhonesFileAndTheLinkIsThenUsed() {
        runBlocking { settings.saveAccount("SAPISID=tv4secretvalue; SID=tv4othersecret", "tv4visitor", "") }
        AudioDiagnostics.setEnabled(true) { "made-up header" }
        AudioDiagnostics.log("test", "tv4 marker line")
        page()
        says(R.string.tv_log_scan)
        assertTrue(qrShown())
        // The remote starts on Close.
        compose.waitForIdle()
        compose.onNodeWithTag("$TAG_SEND_LOG/close", useUnmergedTree = true).assertIsFocused()
        File("build/tv4").apply { mkdirs() }.resolve("tv-send-log.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val url = URI(door!!.url)
        val answer = Socket(url.host, url.port).use { s ->
            s.soTimeout = 10_000
            s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\n\r\n".toByteArray())
            s.getInputStream().readBytes()
        }
        val text = answer.toString(Charsets.UTF_8)
        assertTrue(text.startsWith("HTTP/1.1 200 OK"))
        assertTrue(text, Regex("filename=\"prism-playback-diagnostics-\\d{8}-\\d{4}\\.txt\"").containsMatchIn(text))
        assertArrayEquals("the file made before the door opened", file, answer.copyOfRange(answer.size - file!!.size, answer.size))
        val sent = file!!.toString(Charsets.UTF_8)
        val phones = runBlocking { com.prism.music.ui.screens.settings.diagnosticsFile(app, app.container) }.readText()
        fun headings(t: String) = t.lines().filter { it.startsWith("=====") || it.startsWith("Prism") || it.startsWith("Account:") }
            .map { it.substringBefore(", signed in").substringBefore("; YouTube") }
        assertEquals("the phone's own file", headings(phones), headings(sent))
        assertTrue("tv4 marker line" in sent)
        for (secret in listOf("tv4secretvalue", "tv4othersecret", "tv4visitor", url.path.drop(1), "${url.host}:${url.port}")) {
            assertFalse(secret, secret in sent)
        }
        says(R.string.tv_log_used)
        assertFalse(qrShown())
        closed(door!!)
    }

    @Test fun thePageGoingClosesTheDoor() {
        page()
        says(R.string.tv_log_scan)
        val d = door!!
        assertTrue(portOpen(d))
        shown = false
        compose.waitForIdle()
        closed(d)
    }

    @Test fun leavingPrismClosesTheDoor() {
        page()
        says(R.string.tv_log_scan)
        val d = door!!
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        closed(d)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        says(R.string.tv_log_ran_out)
        assertFalse(qrShown())
    }

    @Test fun withNoHomeNetworkItSaysSoAndShowsNoCode() {
        page(network = false)
        says(R.string.tv_log_no_network)
        assertFalse(qrShown())
    }
}
