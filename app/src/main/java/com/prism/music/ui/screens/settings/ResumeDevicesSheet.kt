package com.prism.music.ui.screens.settings

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.prism.music.R
import com.prism.music.playback.ResumeDevice
import com.prism.music.playback.ResumeOnConnect
import com.prism.music.playback.ResumeRules
import com.prism.music.tr
import com.prism.music.ui.theme.LocalAppSettings

/** "Play when a device connects"'s line: the devices picked, or off. */
internal fun resumeDevicesValue(stored: String): String =
    ResumeRules.devices(stored).joinToString(", ") { it.name }.ifEmpty { tr(R.string.off) }

/** Settings → Car → "Play when a device connects" (1.9.2): the devices picked, taken off with a tap, and Add. */
@Composable
internal fun ResumeDevicesSheet(resume: ResumeOnConnect, onDismiss: () -> Unit) {
    val picked = ResumeRules.devices(LocalAppSettings.current.behavior.resumeDevices)
    val refused by resume.refused.collectAsState()
    val activity: Activity? = LocalActivity.current
    // The paired devices, once Add is tapped; null: not asked for.
    var paired by remember { mutableStateOf<List<ResumeDevice>?>(null) }
    var noPermission by remember { mutableStateOf(picked.isNotEmpty() && resume.needsPermission) }
    var asked by rememberSaveable { mutableStateOf("") }
    // One was added or taken off: back to the list, with Add under it.
    LaunchedEffect(picked) { paired = null }
    val window = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        ResumeRules.devices(asked).firstOrNull()?.let { resume.answered(it, r.resultCode == Activity.RESULT_OK) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        noPermission = !yes
        if (yes) paired = resume.paired()
    }
    RowsSheet(tr(R.string.resume_connect), onDismiss, info = tr(R.string.resume_connect_info)) {
        ResumeDevicesRows(
            picked, paired, noPermission, refused, resume.onlyOffers,
            onAdd = {
                if (Build.VERSION.SDK_INT >= 31 && resume.needsPermission) permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                else { noPermission = false; paired = resume.paired() }
            },
            onPick = { d ->
                asked = ResumeRules.stored(listOf(d))
                activity?.let { a -> resume.pick(a, d) { sender -> window.launch(IntentSenderRequest.Builder(sender).build()) } }
            },
            onRemove = resume::remove,
        )
    }
}

/** What the sheet lists (apart, so it's tested without a sheet's window). [paired]: null until Add is tapped. */
@Composable
internal fun ResumeDevicesRows(
    picked: List<ResumeDevice>,
    paired: List<ResumeDevice>?,
    noPermission: Boolean,
    refused: Boolean,
    onlyOffers: Boolean,
    onAdd: () -> Unit,
    onPick: (ResumeDevice) -> Unit,
    onRemove: (ResumeDevice) -> Unit,
) {
    picked.forEach { d -> LinkRow(d.name, value = tr(R.string.resume_connect_remove), action = true) { onRemove(d) } }
    if (paired.isNullOrEmpty()) LinkRow(tr(R.string.resume_connect_add), action = true) { onAdd() }
    else paired.forEach { d -> LinkRow(d.name, value = tr(R.string.resume_connect_pick), action = true) { onPick(d) } }
    if (paired != null && paired.isEmpty()) ConnectSheetText(tr(R.string.resume_connect_none))
    if (noPermission) ConnectSheetText(tr(R.string.resume_connect_permission))
    if (refused) ConnectSheetText(tr(R.string.resume_connect_refused))
    if (onlyOffers) ConnectSheetText(tr(R.string.resume_connect_offers))
}
