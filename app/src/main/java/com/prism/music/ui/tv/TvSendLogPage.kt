package com.prism.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.prism.music.R
import com.prism.music.connect.Lan
import com.prism.music.connect.LogDoor
import com.prism.music.tr
import com.prism.music.ui.screens.QrCode
import com.prism.music.ui.theme.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Opens the door for [LogDoor]'s file; null when this TV has no home network to open it on. */
internal fun interface TvLogDoors {
    fun open(file: ByteArray, name: String, onEnd: (taken: Boolean) -> Unit): LogDoor?
}

private enum class SendState(val words: Int) {
    MAKING(R.string.tv_log_making),
    OPEN(R.string.tv_log_scan),
    USED(R.string.tv_log_used),
    ENDED(R.string.tv_log_ran_out),
    NO_NETWORK(R.string.tv_log_no_network),
    FAILED(R.string.tv_log_failed),
}

/**
 * #869: "Send to your phone". The phone's diagnostics file is made, then a [LogDoor] opens for it and its address is
 * shown as a QR code. The door is open only while this page is on screen: leaving it, or Prism, closes it.
 */
@Composable
internal fun TvSendLogPage(
    nav: TvNav,
    doors: TvLogDoors = TvLogDoors { file, name, onEnd -> LogDoor.open(Lan.ownAddress(), file, name, onEnd = onEnd) },
) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The ambient screen would take this page's place, and close the door with it.
    HoldsAmbient()
    var round by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(SendState.MAKING) }
    var door by remember { mutableStateOf<LogDoor?>(null) }
    LaunchedEffect(round) {
        door?.close()
        door = null
        state = SendState.MAKING
        val file = withContext(Dispatchers.IO) {
            runCatching { com.prism.music.ui.screens.settings.diagnosticsFile(context, c).let { it.readBytes() to it.name } }.getOrNull()
        }
        state = when {
            file == null -> SendState.FAILED
            // Prism was left while the file was being made: nothing is opened.
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> SendState.ENDED
            else -> {
                door = doors.open(file.first, file.second) { taken -> state = if (taken) SendState.USED else SendState.ENDED }
                if (door == null) SendState.NO_NETWORK else SendState.OPEN
            }
        }
    }
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) door?.close() }
        lifecycle.addObserver(watch)
        onDispose {
            lifecycle.removeObserver(watch)
            door?.close()
        }
    }
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 40.dp).testTag(TAG_SEND_LOG), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr(R.string.tv_log_send), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold), color = scheme.onBackground)
            Spacer(Modifier.height(20.dp))
            Text(tr(state.words), style = MaterialTheme.typography.titleMedium, color = scheme.primary, modifier = Modifier.testTag("$TAG_SEND_LOG/state"))
            Spacer(Modifier.height(16.dp))
            Text(tr(R.string.tv_log_same_wifi), style = MaterialTheme.typography.titleMedium, color = scheme.onBackground)
            Spacer(Modifier.height(16.dp))
            Text(tr(R.string.tv_log_holds), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TvButton(tr(R.string.close), { nav.back() }, Modifier.tvItem("$TAG_SEND_LOG/close", entry = true))
                // Always there, so focus is never left on a button that goes away.
                TvButton(tr(R.string.tv_log_new), { round++ }, Modifier.tvItem("$TAG_SEND_LOG/new"))
            }
        }
        val link = door?.url.takeIf { state == SendState.OPEN }
        if (link != null) {
            Spacer(Modifier.width(48.dp))
            Box(Modifier.size(280.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(18.dp).testTag("$TAG_SEND_LOG/qr")) {
                QrCode(link, Modifier.fillMaxSize())
            }
        }
    }
}

internal const val TAG_SEND_LOG = "tv_send_log"
