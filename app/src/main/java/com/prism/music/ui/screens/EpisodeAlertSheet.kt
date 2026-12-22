package com.prism.music.ui.screens

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.prism.music.R
import com.prism.music.data.ListedEpisode
import com.prism.music.tr
import com.prism.music.ui.components.ActionGroup
import com.prism.music.ui.components.ActionHeader
import com.prism.music.ui.components.ActionItem
import com.prism.music.ui.components.ActionSheet
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons

/** A show's ⋯ menu (1.9.2): "New episodes" on or off, for this show. */
@Composable
internal fun EpisodeAlertSheet(id: String, name: String, art: String?, listed: () -> List<ListedEpisode>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val alerts by c.episodeAlerts.shows.collectAsState()
    val on = id in alerts
    ActionSheet(art, onDismiss) {
        ActionHeader(art, name, tr(R.string.podcast), placeholderIcon = PrismIcons.Podcasts)
        val row = ActionItem(
            PrismIcons.Podcasts, tr(R.string.new_episodes), value = tr(if (on) R.string.on_2 else R.string.off),
            active = on, keepOpen = true, toggle = on,
        ) {
            if (on) c.episodeAlerts.turnOff(id)
            // The switch waits for Android's answer: refused, it stays off and says why.
            else c.needNotifications { allowed ->
                if (allowed) c.episodeAlerts.turnOn(id, name, listed())
                else Toast.makeText(context.applicationContext, tr(R.string.episode_alerts_refused), Toast.LENGTH_LONG).show()
            }
        }
        ActionGroup(null, listOf(row)) { it.onClick() }
    }
}
