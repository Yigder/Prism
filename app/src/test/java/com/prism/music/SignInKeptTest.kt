package com.prism.music

import com.prism.music.data.model.AlbumItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** I430 (1.9.2): nothing but the listener or YouTube ends the sign-in, or empties the library it brought. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SignInKeptTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val net = FakeAccountNet()
    private val made = lazy { TestHooks.network = net.interceptor; AppContainer(app) }
    private val c by made

    @After fun close() {
        TestHooks.network = null
        if (made.isInitialized()) runBlocking { c.settings.editNow { it.clear() } }
        made.closeAfterTest()
    }

    private val cookie = "SAPISID=made-up; __Secure-3PAPISID=made-up"

    private suspend fun signIn() {
        c.settings.saveAccount(cookie, "visitor", "user||")
        until("signed in") { c.settings.current.cookie == cookie }
    }

    /** Restoring a backup made while signed out, accounts included, signed the phone out without a word. */
    @Test fun aBackupMadeSignedOutLeavesTheSignInAlone() = runBlocking {
        signIn()
        val pending = File(app.filesDir, "restore_settings.json")
        pending.writeText("""{"parts":["SETTINGS","ACCOUNTS"],"values":{"pure_black":"b:true"}}""")
        c.backup.applyRestoredSettings()
        until("the settings are in") { c.settings.current.pureBlack }
        assertEquals("still signed in", cookie, c.settings.current.cookie)
        // One with a sign-in still brings it.
        pending.writeText("""{"parts":["ACCOUNTS"],"values":{"cookie":"s:SAPISID=theirs"}}""")
        c.backup.applyRestoredSettings()
        until("theirs") { c.settings.current.cookie == "SAPISID=theirs" }
    }

    /** YouTube answering as signed out has empty lists: Library showed them as if everything had gone. */
    @Test fun aLibraryAnsweredAsSignedOutStaysAsItWas() = runBlocking {
        net.answer = { endpoint, _, _ -> if (endpoint == "browse") 200 to SIGNED_OUT else null }
        signIn()
        c.library.albums.value = listOf(AlbumItem("MPREb_1", "Made-up", "Someone", null))
        c.library.sync()
        assertEquals(false, c.innerTube.seen.value?.of(c.settings.current)?.signedIn)
        assertEquals(listOf("MPREb_1"), c.library.albums.value.map { it.id })
        // Taken as the account, an emptied library is one.
        net.answer = { endpoint, _, _ -> if (endpoint == "browse") 200 to SIGNED_OUT.replace("true", "false") else null }
        c.library.sync()
        assertEquals(emptyList<String>(), c.library.albums.value.map { it.id })
    }

    /** Google refusing the connection (403 and its "Sorry..." page, no JSON) isn't a sign-out: all stays, and Home says nothing. */
    @Test fun googlesSorryPageLeavesSignInAndLibraryAlone() = runBlocking {
        net.answer = { _, _, _ -> 403 to "<!DOCTYPE html><html><head><title>Sorry...</title></head><body>We're sorry...</body></html>" }
        signIn()
        c.library.albums.value = listOf(AlbumItem("MPREb_1", "Made-up", "Someone", null))
        repeat(3) { c.library.sync() }
        assertEquals(listOf("MPREb_1"), c.library.albums.value.map { it.id })
        assertEquals("still signed in", cookie, c.settings.current.cookie)
        assertEquals("YouTube said nothing of the sign-in", null, c.innerTube.seen.value)
        assertEquals(null, c.innerTube.signInWatch.ended.value)
        assertEquals(null, c.signInEnd.card.value)
    }

    private companion object {
        const val SIGNED_OUT = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":true}},"contents":{"sectionListRenderer":{"contents":[]}}}"""
    }
}
