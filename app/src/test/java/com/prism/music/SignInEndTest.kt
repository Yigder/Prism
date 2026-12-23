package com.prism.music

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.prism.music.data.SignInEnd
import com.prism.music.data.SignInEnd.Why
import com.prism.music.data.innertube.SignInWatch
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.screens.SignInEndedCard
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * I430 (1.9.2): songs didn't play and only then a listener found they had been signed out of YouTube Music. When the sign-in
 * ends without their doing Home says so, once, and the playback log says why.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = android.app.Application::class)
class SignInEndTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val net = FakeAccountNet()
    private val made = lazy { TestHooks.network = net.interceptor; AppContainer(app) }
    private val c by made
    private val prefs get() = app.getSharedPreferences(SignInEnd.PREFS, Context.MODE_PRIVATE)

    @After fun close() {
        TestHooks.network = null
        if (made.isInitialized()) runBlocking { c.settings.editNow { it.clear() } }
        made.closeAfterTest()
    }

    private val cookie = "SAPISID=made-up; __Secure-3PAPISID=made-up"
    private val mark = SignInWatch.mark(cookie)

    private suspend fun signIn(cookie: String = this.cookie) {
        c.settings.saveAccount(cookie, "visitor", "user||")
        until("signed in") { c.settings.current.cookie == cookie }
    }

    // ---- What Home says

    @Test fun aSignInYouTubeEndedIsSaidOnce() {
        val end = SignInEnd(prefs)
        end.ended(Why.YOUTUBE, mark)
        assertEquals(Why.YOUTUBE, end.card.value)
        assertEquals("still to be said after a restart", Why.YOUTUBE, SignInEnd(prefs).card.value)
        end.dismiss()
        end.ended(Why.YOUTUBE, mark)
        assertNull("put away, it stays away", end.card.value)
        val later = SignInEnd(prefs)
        later.ended(Why.YOUTUBE, mark)
        assertNull("also after a restart", later.card.value)
        later.ended(Why.YOUTUBE, mark + 1)
        assertEquals("another sign-in that ends is news", Why.YOUTUBE, later.card.value)
    }

    @Test fun signingInAgainLeavesNothingToSay() {
        for (why in listOf(Why.YOUTUBE, Why.RESTORED)) {
            val end = SignInEnd(prefs)
            end.ended(why, mark)
            end.signInIs(mark)
            assertEquals("the same sign-in", why, end.card.value)
            end.signInIs(mark + 1)
            assertNull("$why, a new one", end.card.value)
        }
    }

    @Test fun oneselfSignedOutThereIsNothingToSay() {
        val end = SignInEnd(prefs)
        end.ended(Why.YOUTUBE, mark)
        end.ended(Why.LISTENER, 0)
        assertNull(end.card.value)
        // Restored signs out by itself: that's what Home is saying.
        end.ended(Why.RESTORED, mark)
        end.signInIs(null)
        assertEquals(Why.RESTORED, end.card.value)
    }

    @Test fun takenAfterAllItIsNotSaidAndCanBeSaidAgain() {
        val end = SignInEnd(prefs)
        end.ended(Why.YOUTUBE, mark)
        end.taken()
        assertNull(end.card.value)
        end.ended(Why.YOUTUBE, mark)
        assertEquals(Why.YOUTUBE, end.card.value)
    }

    @Test fun theLogSaysWhyAndHoldsNothingOfTheAccount() {
        var at = 1_000_000L
        val end = SignInEnd(prefs) { at }
        assertEquals("", end.lastText)
        end.ended(Why.YOUTUBE, mark)
        at += 5 * 3_600_000L
        assertEquals("; sign-in last ended 5 h ago: YouTube no longer takes it", end.lastText)
        assertFalse(prefs.all.values.any { "made-up" in it.toString() })
    }

    /** YouTube's answers, the settings and the card together, as the app wires them. */
    @Test fun youTubeEndingTheSignInReachesHomeAndNewOnesClearIt() = runBlocking {
        var clock = 0L
        c.innerTube.signInWatch.now = { clock }
        c.signInEnd.follow(c.scope, c.innerTube, c.settings.flow)
        net.answer = { _, _, _ -> 200 to SIGNED_OUT }
        signIn()
        repeat(4) { c.innerTube.post(if (it % 2 == 0) "browse" else "next", kotlinx.serialization.json.JsonObject(emptyMap())); clock += 30_000 }
        until("Home has it") { c.signInEnd.card.value == Why.YOUTUBE }
        assertTrue("the sign-in itself stays", c.settings.current.isLoggedIn)
        signIn("SAPISID=another; __Secure-3PAPISID=another")
        until("signed in again") { c.signInEnd.card.value == null }
    }

    @Test fun theCardSaysItPlainlyWithAWayBackIn() {
        var signIn = 0
        var away = 0
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c, LocalAppSettings provides AppSettings()) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    androidx.compose.foundation.layout.Column {
                        SignInEndedCard(Why.YOUTUBE, { away++ }) { signIn++ }
                    }
                }
            }
        }
        compose.onNodeWithText("You're signed out of YouTube Music").assertIsDisplayed()
        compose.onNodeWithText("YouTube ended your sign-in", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sign in").performClick()
        compose.onNodeWithText("Dismiss").performClick()
        compose.runOnIdle { assertEquals(1 to 1, signIn to away) }
    }

    /** Signing in again without signing out first: another account mustn't get the last one's lists and waiting likes. */
    @Test fun signedInAgainAsSomeoneElse() {
        assertFalse(SignInEnd.otherAccount("user||", "user||"))
        assertTrue(SignInEnd.otherAccount("user||", "other||"))
        assertTrue("another channel", SignInEnd.otherAccount("brand||user", "user||"))
        assertTrue("YouTube didn't say", SignInEnd.otherAccount("user||", null))
        assertTrue(SignInEnd.otherAccount("", ""))
    }

    @Test fun aDamagedSettingsFileIsOnlyReportedWithASignInInIt() {
        assertTrue(com.prism.music.data.prefs.SettingsRepository.heldSignIn(byteArrayOf(0, -1, 7) + "x cookie SID=1; SAPISID=made-up".toByteArray()))
        assertFalse(com.prism.music.data.prefs.SettingsRepository.heldSignIn(ByteArray(64)))
    }

    private companion object {
        const val SIGNED_OUT = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":true}}}"""
    }
}
