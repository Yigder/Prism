package com.prism.music

import android.app.Application
import androidx.activity.ComponentActivity
import com.prism.music.ui.player.setBarIcons
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android 8 and 9, Prism dark on a light phone: the strip behind the navigation buttons goes dark with Prism. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavStripOldPhoneTest {
    @Suppress("DEPRECATION")
    @Test fun theStripFollowsPrismsThemeNotThePhones() {
        // Said to be Android 9: only the system images Prism's other tests use are on this PC.
        val real = android.os.Build.VERSION.SDK_INT
        saidToBe(28)
        try { theStripFollows() } finally { saidToBe(real) }
    }

    /** AndroidX picks its way of drawing behind the bars once and keeps it: picked anew, or an earlier test's stays. */
    private fun saidToBe(sdk: Int) {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION::class.java, "SDK_INT", sdk)
        org.robolectric.util.ReflectionHelpers.setStaticField(Class.forName("androidx.activity.EdgeToEdge"), "Impl", null)
    }

    @Suppress("DEPRECATION")
    private fun theStripFollows() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.prismEdgeToEdge()
        val window = activity.window
        val light = android.graphics.Color.argb(0xe6, 0xff, 0xff, 0xff)
        val dark = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        assertEquals("a light phone's strip until Prism says", light, window.navigationBarColor)
        setBarIcons(window, window.decorView, statusLight = false, navLight = false)
        assertEquals(dark, window.navigationBarColor)
        setBarIcons(window, window.decorView, statusLight = true, navLight = true)
        assertEquals(light, window.navigationBarColor)
    }
}
