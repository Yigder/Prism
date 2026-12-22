package com.prism.music.playback

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.container
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import java.io.File
import java.time.Duration

/**
 * "Play when a device connects" (1.9.2) through Android's side of it: the word that a device connected, the wait for its
 * sound, the start in the foreground, and the notification where Android doesn't let Prism start. The rules themselves are
 * [com.prism.music.ResumeRulesTest]'s.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ResumeOnConnectTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private val resume get() = c.resumeOnConnect
    private val address = "AA:BB:CC:DD:9A:BC"
    private val output = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
    private val files get() = listOf(File(app.filesDir, "queue.json"), File(app.filesDir, "queue-place.json"))
    private var service: ServiceController<PlaybackService>? = null

    private fun audio() = shadowOf(app.getSystemService(AudioManager::class.java))
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) { if (System.currentTimeMillis() > end) throw AssertionError(what); idle(); Thread.sleep(10) }
    }

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_CONNECT)
        files.forEach { it.delete() }
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, true)
        val songs = listOf("a", "b").map { Song("resume_$it", "Track $it", listOf(ArtistRef("Artist")), durationSec = 200) }
        files[0].writeText(InnerTube.json.encodeToString(SavedQueue.serializer(), SavedQueue(songs, index = 1, positionMs = 45_000L, title = "Evening Mix")))
        c.settings.setResumeDevices(ResumeRules.stored(listOf(ResumeDevice(address, output.productName.toString().trim()))))
        until("the device is stored") { resume.devices.size == 1 }
        while (shadowOf(app).nextStartedService != null) Unit
    }

    @After fun tearDown() {
        service?.let { runCatching { it.destroy() } }
        PlaybackServices.running = null
        resume.removeAll()
        until("nothing is picked") { resume.devices.isEmpty() }
        files.forEach { it.delete() }
    }

    /** Connects [address] and lets the wait for its sound pass. */
    private fun connect() {
        val job = resume.connected(address)!!
        val end = System.currentTimeMillis() + 10_000
        while (!job.isCompleted) {
            assertTrue("the job ends", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)); Thread.sleep(5)
        }
    }

    private fun offered() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.any {
        it.extras.getCharSequence("android.title")?.contains("connected") == true
    }

    @Test fun aPickedDeviceStartsTheServiceWhichPlaysTheSavedQueue() {
        audio().setOutputDevices(listOf(output))
        connect()
        val started = shadowOf(app).nextStartedService
        assertEquals(ResumeOnConnect.ACTION_RESUME, started?.action)
        assertFalse(offered())

        val s = Robolectric.buildService(PlaybackService::class.java).also { service = it }.create()
        s.get().onStartCommand(started, 0, 1)
        assertEquals("the saved queue", 2, s.get().player.mediaItemCount)
        assertEquals("where it stopped", 1, s.get().player.currentMediaItemIndex)
        assertTrue("it plays", s.get().player.playWhenReady)
    }

    @Test fun aDeviceNobodyPickedDoesNothing() {
        assertNull(resume.connected("11:22:33:44:55:66"))
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun withoutItsSoundOrDuringACallNothingStarts() {
        connect()
        assertNull("no output from the device", shadowOf(app).nextStartedService)
        audio().setOutputDevices(listOf(output))
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        connect()
        assertNull("a call", shadowOf(app).nextStartedService)
        assertFalse("and no notification either", offered())
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
    }

    @Test fun goingOffCallsTheWaitingStartOff() {
        audio().setOutputDevices(listOf(output))
        val job = resume.connected(address)!!
        resume.dropped(address)
        idle()
        assertTrue(job.isCancelled)
        assertTrue(resume.memory().devices.getValue(address).let { it.connectedAt > 0 && it.droppedAt >= it.connectedAt })
        connect()
        assertNull("a flaky connection", shadowOf(app).nextStartedService)
    }

    @Test fun aPhoneWithoutCompanionSupportGetsTheNotification() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, false)
        assertTrue(resume.onlyOffers)
        audio().setOutputDevices(listOf(output))
        connect()
        assertNull(shadowOf(app).nextStartedService)
        assertTrue("a notification to tap", offered())
    }

    /** The service asks once more, as something may have started meanwhile; a tap on the notification is the listener's own word. */
    @Test fun theServiceStartsForATapAndLeavesTheForegroundWhenItMayNot() {
        val s = Robolectric.buildService(PlaybackService::class.java).also { service = it }.create()
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        s.get().onStartCommand(Intent(ResumeOnConnect.ACTION_RESUME), 0, 1)
        assertFalse(s.get().player.playWhenReady)
        assertEquals("Android wants the foreground first", 1570, shadowOf(s.get()).lastForegroundNotificationId)
        assertTrue(shadowOf(s.get()).isForegroundStopped)
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        s.get().onStartCommand(Intent(ResumeOnConnect.ACTION_RESUME_TAPPED), 0, 2)
        assertTrue(s.get().player.playWhenReady)
    }

    @Test fun theReceiverIsOnOnlyWhileADeviceIsPickedAndReadsAndroidsWord() {
        val receiver = ComponentName(app, ResumeDeviceReceiver::class.java)
        fun on() = app.packageManager.getComponentEnabledSetting(receiver) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        // Listed without Android's association (a restored backup): it goes off the list, and the receiver stays off.
        resume.tidy()
        until("taken off") { resume.devices.isEmpty() }
        assertFalse(on())
        // A phone without companion support has no association to miss.
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, false)
        c.settings.setResumeDevices(ResumeRules.stored(listOf(ResumeDevice(address, "Car"))))
        until("stored") { resume.devices.size == 1 }
        resume.tidy()
        assertTrue(on())
        val device: BluetoothDevice = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address)
        ResumeDeviceReceiver().onReceive(
            app, Intent(ResumeDeviceReceiver.ACTION).putExtra(BluetoothDevice.EXTRA_DEVICE, device).putExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED),
        )
        assertNotNull(resume.memory().devices[address])
        resume.remove(resume.devices.single())
        until("removed") { resume.devices.isEmpty() }
        assertFalse(on())
    }
}
