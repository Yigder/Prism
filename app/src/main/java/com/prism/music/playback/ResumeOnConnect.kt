package com.prism.music.playback

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.media3.common.Player
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.container
import com.prism.music.data.Notifications
import com.prism.music.data.addressOrBlank
import com.prism.music.data.innertube.InnerTube
import com.prism.music.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Play when a device connects" (1.9.2, a trial, off until the listener picks a device): the car or headphones picked in
 * Settings → Car connect, and Prism plays on from where it stopped.
 *
 * Android tells [ResumeDeviceReceiver] when a device's sound connects. From Android 12 that gives no right to start
 * playback in the background; the device picked in Android's own window ([associate]) does. Without that (no companion
 * support on the phone, or a refused start) a notification offers the music instead. What each Android version allows is
 * written out in `resume/rules.md` of the 1.9.2 notes; whether to start is [ResumeRules].
 */
class ResumeOnConnect(private val context: Context, private val c: AppContainer) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val waiting = HashMap<String, Job>()

    /** Not in backups or a new phone's copy: it's about this phone's connections. */
    private val file = File(context.noBackupFilesDir, "resume-on-connect.json")
    private val lock = Any()
    private var kept: ResumeMemory? = null

    val devices: List<ResumeDevice> get() = ResumeRules.devices(c.settings.current.behavior.resumeDevices)

    // ------------------------------------------------------------ Why the music stopped

    internal fun memory(): ResumeMemory = synchronized(lock) {
        kept ?: (runCatching { InnerTube.json.decodeFromString(ResumeMemory.serializer(), file.readText()) }.getOrNull() ?: ResumeMemory()).also { kept = it }
    }

    private fun remember(change: (ResumeMemory) -> ResumeMemory) {
        if (devices.isEmpty()) return
        // Known at once, in the order things happened; the file follows.
        synchronized(lock) {
            val was = memory()
            kept = change(was).also { if (it == was) return }
        }
        c.scope.launch(Dispatchers.IO) {
            synchronized(lock) { kept?.let { runCatching { file.writeText(InnerTube.json.encodeToString(ResumeMemory.serializer(), it)) } } }
        }
    }

    /** The player was asked to play, or stopped ([byListener]: a pause; not a lost connection, another app or the queue's end). */
    fun playChanged(plays: Boolean, byListener: Boolean) {
        val now = System.currentTimeMillis()
        remember { if (plays) it.played() else it.stopped(if (byListener) ResumeStop.LISTENER else ResumeStop.OTHER, now) }
    }

    /** The sleep timer ended the music. */
    fun sleepEnded() {
        val now = System.currentTimeMillis()
        remember { it.stopped(ResumeStop.SLEEP, now) }
    }

    // ------------------------------------------------------------ A device connects or goes off

    /** A device's sound went off: its time is kept, and a start still waiting for it is called off. */
    internal fun dropped(address: String) {
        if (devices.none { it.address.equals(address, ignoreCase = true) }) return
        waiting.remove(address.uppercase())?.cancel()
        val now = System.currentTimeMillis()
        remember { it.dropped(address, now) }
        say("a picked device disconnected")
    }

    /** A device's sound connected. The job ends within a receiver's time. */
    internal fun connected(address: String): Job? {
        val device = devices.firstOrNull { it.address.equals(address, ignoreCase = true) } ?: return null
        waiting.remove(device.address)?.cancel()
        val now = System.currentTimeMillis()
        val before = memory().devices[device.address] ?: DeviceTimes()
        remember { it.connected(device.address, now) }
        say("a picked device connected")
        return c.scope.launch(Dispatchers.Main) {
            // Its output comes a moment after the connection: before that, music would come from the phone's own speaker.
            var waited = 0L
            while (!hasOutput(device)) {
                if (waited >= OUTPUT_WAIT_MS) { say("no sound output from the device after ${waited / 1000} s: nothing started"); return@launch }
                delay(STEP_MS); waited += STEP_MS
            }
            // Many cars press Play themselves: theirs comes first, and Prism then finds the music on.
            delay(SETTLE_MS)
            val saved = withContext(Dispatchers.IO) { savedResumption(context) }
            val answer = decide(before, saved != null)
            say("a picked device's sound is ready: $answer")
            if (answer != ResumeAnswer.START) return@launch
            coming = device to before
            if (!start()) offer(device)
        }.also { waiting[device.address] = it }
    }

    /** The device a start was asked for, with its times from before this connection: the service asks once more ([mayStart]). */
    private var coming: Pair<ResumeDevice, DeviceTimes>? = null

    private fun decide(before: DeviceTimes, saved: Boolean): ResumeAnswer {
        val player = c.player.player
        val usages = runCatching { audio.activePlaybackConfigurations.map { it.audioAttributes.usage } }.getOrDefault(emptyList())
        return ResumeRules.decide(
            ResumeFacts(
                picked = true,
                inCall = audio.mode != AudioManager.MODE_NORMAL || usages.any { it in CALLS },
                alarm = AudioAttributes.USAGE_ALARM in usages,
                otherSound = usages.any { it in SOUNDS },
                playing = player?.let { it.playWhenReady && (it.playbackState == Player.STATE_BUFFERING || it.playbackState == Player.STATE_READY) } == true,
                elsewhere = c.castingNow || c.queue.followingHost,
                hasMusic = saved || (player?.mediaItemCount ?: 0) > 0,
                memory = memory(), times = before, now = System.currentTimeMillis(),
            ),
        )
    }

    /** The service's last look before it plays: something may have started while it came up. */
    internal fun mayStart(): Boolean {
        val answer = decide(coming?.second ?: return false, saved = true)
        say(if (answer == ResumeAnswer.START) "starting" else "not started after all: $answer")
        return answer == ResumeAnswer.START
    }

    /** The service was started but Android kept it from playing: the notification offers the music. */
    internal fun startFailed(why: String) {
        say("couldn't start ($why): offering a notification")
        coming?.let { offer(it.first) }
    }

    private fun hasOutput(device: ResumeDevice): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in OUTPUTS && ResumeRules.isOutputOf(device, runCatching { it.addressOrBlank() }.getOrDefault(""), it.productName?.toString().orEmpty())
    }

    /** False when Android doesn't let Prism start playback from here. */
    private fun start(): Boolean {
        if (Build.VERSION.SDK_INT >= 31 && !companions) { say("no companion support on this phone: offering a notification"); return false }
        return try {
            ContextCompat.startForegroundService(context, serviceIntent(ACTION_RESUME))
            true
        } catch (e: RuntimeException) { // ForegroundServiceStartNotAllowedException on 12+
            say("Android refused the start (${e.javaClass.simpleName}): offering a notification")
            false
        }
    }

    private fun serviceIntent(action: String) = Intent(context, PlaybackServices.target(context)).setAction(action)

    /** "Your car connected: tap to play on". */
    private fun offer(device: ResumeDevice) {
        val tap = PendingIntent.getForegroundService(
            context, NOTIFICATION_ID, serviceIntent(ACTION_RESUME_TAPPED), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        Notifications.post(context, Notifications.RESUME, NOTIFICATION_ID, tr(R.string.resume_connect_ready, device.name), tr(R.string.resume_connect_tap), null) {
            it.setContentIntent(tap).setTimeoutAfter(OFFER_MS)
        }
    }

    // ------------------------------------------------------------ Picking devices (Settings → Car)

    /** Whether this phone has Bluetooth at all (a TV has it too, but it isn't carried to a car: the row isn't there). */
    val possible: Boolean get() = !c.isTv && context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)

    private val companions: Boolean get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)

    /** This phone can only offer the music in a notification. */
    val onlyOffers: Boolean get() = Build.VERSION.SDK_INT >= 31 && !companions

    /** Android 12+ asks before an app may see the paired devices; older versions don't. */
    val needsPermission: Boolean get() = Build.VERSION.SDK_INT >= 31 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED

    /** The phone's paired headphones, speakers and cars that aren't picked yet. */
    @SuppressLint("MissingPermission") // [needsPermission] is asked before
    fun paired(): List<ResumeDevice> {
        if (needsPermission) return emptyList()
        val picked = devices.map { it.address }.toSet()
        return runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().filter { d ->
                val kind = d.bluetoothClass ?: return@filter true
                kind.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO || kind.hasService(BluetoothClass.Service.AUDIO)
            }.map { ResumeDevice(it.address.uppercase(), it.name?.trim().orEmpty().ifEmpty { it.address }) }
        }.getOrDefault(emptyList()).filter { it.address !in picked }.sortedBy { it.name.lowercase() }
    }

    private val _refused = MutableStateFlow(false)
    /** Android's window didn't add the last device. */
    val refused: StateFlow<Boolean> = _refused

    /**
     * Picks [device]. On Android 12+ Android's own window asks about it first ([ask] shows it): that is what lets Prism
     * start for it later. Android 8 to 11 need no window, and a phone without one gets the notification.
     */
    fun pick(activity: Activity, device: ResumeDevice, ask: (IntentSender) -> Unit) {
        _refused.value = false
        if (Build.VERSION.SDK_INT < 31 || !companions || associated(device.address)) { add(device); return }
        val request = AssociationRequest.Builder().setSingleDevice(true)
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(device.address).build()).build()
        val answers = object : CompanionDeviceManager.Callback() {
            @Deprecated("Android 12's name for onAssociationPending") override fun onDeviceFound(sender: IntentSender) = ask(sender)
            override fun onAssociationPending(sender: IntentSender) = ask(sender)
            override fun onAssociationCreated(info: AssociationInfo) = add(device)
            override fun onFailure(error: CharSequence?) { say("Android's window didn't add the device: $error"); _refused.value = true }
        }
        // (Asked from the activity: Android puts its window over it.)
        runCatching { activity.getSystemService(CompanionDeviceManager::class.java).associate(request, answers, null) }
            .onFailure { say("no association: ${it.javaClass.simpleName}"); _refused.value = true }
    }

    /** Android's window closed. Android 12 says only here that the device was added; later ones said so already. */
    fun answered(device: ResumeDevice, ok: Boolean) {
        if (ok && associated(device.address)) add(device) else if (devices.none { it.address == device.address }) _refused.value = !ok
    }

    private fun add(device: ResumeDevice) = put(devices.filter { it.address != device.address } + device)

    /** Takes [device] off the list, and Android's association with it. */
    fun remove(device: ResumeDevice) {
        dissociate(device.address)
        put(devices.filter { it.address != device.address })
    }

    fun removeAll() { devices.forEach { dissociate(it.address) }; put(emptyList()) }

    private fun put(list: List<ResumeDevice>) {
        c.settings.setResumeDevices(ResumeRules.stored(list))
        listen(list.isNotEmpty())
        if (list.isEmpty()) c.scope.launch(Dispatchers.IO) { synchronized(lock) { kept = null; file.delete() } }
    }

    /**
     * At Prism's start: devices from a restored backup or taken away in Android's settings go off the list (Android would
     * refuse them), and the receiver is on only while something is picked.
     */
    fun tidy() {
        val list = devices
        if (list.isEmpty()) { if (listens()) listen(false); return }
        val stay = if (Build.VERSION.SDK_INT >= 31 && companions) list.filter { associated(it.address) } else list
        if (stay != list) { say("${list.size - stay.size} picked devices are no longer allowed: taken off"); put(stay) } else listen(true)
    }

    private val receiver get() = ComponentName(context, ResumeDeviceReceiver::class.java)
    private fun listens() = context.packageManager.getComponentEnabledSetting(receiver) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun listen(on: Boolean) {
        if (on != listens()) runCatching {
            context.packageManager.setComponentEnabledSetting(
                receiver, if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP,
            )
        }
    }

    private fun companionManager(): CompanionDeviceManager? = if (companions) context.getSystemService(CompanionDeviceManager::class.java) else null

    @Suppress("DEPRECATION")
    private fun associated(address: String): Boolean = runCatching {
        val m = companionManager() ?: return false
        if (Build.VERSION.SDK_INT >= 33) m.myAssociations.any { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
        else m.associations.any { it.equals(address, ignoreCase = true) }
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun dissociate(address: String) {
        runCatching {
            val m = companionManager() ?: return
            if (Build.VERSION.SDK_INT >= 33) m.myAssociations.filter { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }.forEach { m.disassociate(it.id) }
            else m.associations.filter { it.equals(address, ignoreCase = true) }.forEach { m.disassociate(it) }
        }.onFailure { say("couldn't end the association: ${it.javaClass.simpleName}") }
    }

    private fun say(line: String) {
        android.util.Log.i("PrismControl", "play on connect: $line")
        AudioDiagnostics.log("control", "play on connect: $line")
    }

    companion object {
        /** To [PlaybackService]: a picked device connected / the notification was tapped. */
        const val ACTION_RESUME = "com.prism.music.RESUME_ON_CONNECT"
        const val ACTION_RESUME_TAPPED = "com.prism.music.RESUME_ON_CONNECT_TAPPED"
        internal const val NOTIFICATION_ID = 4103
        private const val OFFER_MS = 30 * 60_000L

        // Together under the 10 s a receiver has.
        private const val OUTPUT_WAIT_MS = 6_000L
        private const val STEP_MS = 250L
        private const val SETTLE_MS = 2_000L

        private val OUTPUTS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23 /* hearing aid */, 26 /* LE headset */, 27 /* LE speaker */)
        private val CALLS = setOf(
            AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING, AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
        )
        /** What counts as another app's sound; a navigation voice or a message's ping doesn't. */
        private val SOUNDS = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN, AudioAttributes.USAGE_ASSISTANT)
    }
}

/** Android's word that a Bluetooth device's sound connected or went off. Switched on only while a device is picked. */
class ResumeDeviceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val address = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address ?: return
        val resume = context.container.resumeOnConnect
        when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
            BluetoothProfile.STATE_DISCONNECTED -> resume.dropped(address)
            BluetoothProfile.STATE_CONNECTED -> {
                val job = resume.connected(address) ?: return
                // Held until the start is asked for: without it Android may stop Prism while it waits for the output.
                val held: PendingResult? = goAsync()
                job.invokeOnCompletion { runCatching { held?.finish() } }
            }
        }
    }

    companion object { const val ACTION = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" }
}
