package com.prism.music.ui.screens

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.podcast.Opml
import com.prism.music.data.podcast.OpmlException
import com.prism.music.data.podcast.OpmlProblem
import com.prism.music.data.podcast.OpmlProgress
import com.prism.music.data.podcast.RssPodcasts
import com.prism.music.data.friendlyMessage
import com.prism.music.tr
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.components.PrismProgressBar
import com.prism.music.ui.components.PrismTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val OPML_NAME = "Prism Music podcasts.opml"

/** Moving the RSS shows in and out as a subscription list (OPML): [import] and [export] each open the file picker. */
class OpmlActions(val import: () -> Unit, val export: () -> Unit)

/**
 * The pickers, and an import's progress and result. It belongs at the page's top, outside the dialog that offers the
 * two, since that dialog is gone by the time a file has been picked.
 */
@Composable
fun rememberOpmlActions(): OpmlActions {
    val c = LocalContainer.current
    val context = LocalContext.current.applicationContext
    // Any file: apps and file providers give OPML all sorts of types, or none. What's in it decides.
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importList(c, context, uri)
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) exportList(c, context, uri)
    }
    val progress by c.opmlImport.progress.collectAsState()
    // Back or a tap outside puts the progress away, not the import; the page shows it again when it's next opened.
    var hidden by remember { mutableStateOf(false) }
    progress?.let { p ->
        if (p.finished) OpmlResultDialog(p, onDone = c.opmlImport::dismiss)
        else if (!hidden) OpmlProgressDialog(p, onHide = { hidden = true }, onCancel = c.opmlImport::cancel)
    }
    return remember(open, create) {
        OpmlActions(import = { hidden = false; open.launch(arrayOf("*/*")) }, export = { create.launch(OPML_NAME) })
    }
}

/** Both run in the app's scope: leaving the page while a file is read or written doesn't cut it off. */
private fun importList(c: AppContainer, context: Context, uri: Uri) {
    c.scope.launch(Dispatchers.IO) {
        val problem = try {
            val feeds = context.contentResolver.openInputStream(uri)?.use(Opml::read) ?: throw OpmlException(OpmlProblem.NOT_A_LIST)
            if (feeds.isEmpty()) R.string.opml_no_feeds else {
                c.opmlImport.start(feeds)
                null
            }
        } catch (e: OpmlException) {
            if (e.problem == OpmlProblem.TOO_BIG) R.string.opml_too_big else R.string.opml_not_a_list
        } catch (e: Exception) {
            // The file went away, or its provider wouldn't open it.
            R.string.opml_not_a_list
        }
        if (problem != null) toast(context, tr(problem))
    }
}

private fun exportList(c: AppContainer, context: Context, uri: Uri) {
    c.scope.launch(Dispatchers.IO) {
        val said = try {
            val bytes = Opml.write(c.rssPodcasts.shows.value).toByteArray(Charsets.UTF_8)
            // "wt": a longer file written over keeps nothing of its old end.
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            tr(R.string.saved, OPML_NAME)
        } catch (e: Exception) {
            tr(R.string.couldn_t_save, e.friendlyMessage())
        }
        toast(context, said)
    }
}

private suspend fun toast(context: Context, text: String) = withContext(Dispatchers.Main) {
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

/** The two actions, as the "Add a podcast by RSS" dialog offers them. Export only with a show to export. */
@Composable
internal fun OpmlChoices(canImport: Boolean, canExport: Boolean, onImport: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        PrismTextButton(onClick = onImport, enabled = canImport) { Text(tr(R.string.opml_import)) }
        if (canExport) {
            PrismTextButton(onClick = onExport) { Text(tr(R.string.opml_export)) }
            Text(tr(R.string.opml_export_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun OpmlProgressDialog(p: OpmlProgress, onHide: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onHide,
        title = { Text(tr(R.string.opml_importing)) },
        text = {
            Column {
                Text(tr(R.string.opml_progress, p.done, p.total))
                PrismProgressBar({ p.done.toFloat() / p.total.coerceAtLeast(1) }, Modifier.fillMaxWidth().padding(top = 10.dp))
            }
        },
        confirmButton = { PrismTextButton(onClick = onCancel) { Text(tr(R.string.cancel)) } },
    )
}

@Composable
internal fun OpmlResultDialog(p: OpmlProgress, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(tr(if (p.cancelled) R.string.opml_stopped else R.string.opml_done)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr(R.string.opml_added, p.added))
                if (p.already > 0) Text(tr(R.string.opml_already, p.already))
                if (p.overLimit > 0) Text(tr(R.string.opml_full, RssPodcasts.MAX_SHOWS, p.overLimit), Modifier.padding(top = 8.dp))
                if (p.failed.isNotEmpty()) {
                    Text(tr(R.string.opml_failed, p.failed.size), Modifier.padding(top = 8.dp, bottom = 4.dp))
                    p.failed.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
        confirmButton = { PrismTextButton(onClick = onDone) { Text(tr(R.string.done)) } },
    )
}
