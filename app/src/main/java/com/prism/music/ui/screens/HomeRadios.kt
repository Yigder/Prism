package com.prism.music.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.prism.music.R
import com.prism.music.data.SavedRadio
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.SectionStyle
import com.prism.music.tr
import com.prism.music.ui.components.ActionGroup
import com.prism.music.ui.components.ActionHeader
import com.prism.music.ui.components.ActionItem
import com.prism.music.ui.components.ActionSheet
import com.prism.music.ui.components.SectionHeader
import com.prism.music.ui.components.runAction
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons

/** Home's Radios row (F17): "Build a radio", then the radios kept. Drawn in the style picked for it in Customize Home. */
@Composable
internal fun RadiosSection(cfg: HomeSectionConfig) {
    val c = LocalContainer.current
    val saved by c.savedRadios.items.collectAsState()
    val build = HomeEntry(
        "radio:build", tr(R.string.build_radio), tr(R.string.build_radio_card), icon = PrismIcons.Add,
        fill = Brush.linearGradient(listOf(Color(0xFF5B45C9), Color(0xFF2A2160))), onFill = true,
    ) { c.radios.open() }
    SavedRadios(cfg.name ?: tr(R.string.section_radios), cfg.style, saved, build)
}

/** Library's Radios row: the radios kept, nothing while there are none. */
@Composable
internal fun LibraryRadios() {
    val c = LocalContainer.current
    val saved by c.savedRadios.items.collectAsState()
    if (saved.isNotEmpty()) SavedRadios(tr(R.string.section_radios), SectionStyle.CAROUSEL, saved, null)
}

/** A tap starts a saved radio; holding it offers to rename or remove it. */
@Composable
private fun SavedRadios(title: String, style: SectionStyle, saved: List<SavedRadio>, first: HomeEntry?) {
    val c = LocalContainer.current
    var held by remember { mutableStateOf<SavedRadio?>(null) }
    var renaming by remember { mutableStateOf<SavedRadio?>(null) }
    val entries = listOfNotNull(first) + saved.map { r ->
        HomeEntry(
            "radio:${r.id}", r.name, r.recipe.picks.joinToString(", ") { it.title },
            image = r.recipe.picks.firstNotNullOfOrNull { it.thumbnail }, icon = PrismIcons.Radio,
            onLongClick = { held = r },
        ) { c.radios.start(r.recipe, r.name, r.id) }
    }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
        SectionHeader(title)
        StyledEntries(style, entries)
    }
    held?.let { r ->
        ActionSheet(r.recipe.picks.firstNotNullOfOrNull { it.thumbnail }, { held = null }) { close ->
            ActionHeader(r.recipe.picks.firstNotNullOfOrNull { it.thumbnail }, r.name, r.recipe.picks.joinToString(", ") { it.title }, placeholderIcon = PrismIcons.Radio)
            ActionGroup(
                null,
                listOf(
                    ActionItem(PrismIcons.Radio, tr(R.string.start_radio)) { c.radios.start(r.recipe, r.name, r.id) },
                    ActionItem(PrismIcons.Edit, tr(R.string.rename)) { renaming = r },
                    ActionItem(PrismIcons.Delete, tr(R.string.remove), danger = true) { c.savedRadios.remove(r.id) },
                ),
            ) { runAction(it, close) }
        }
    }
    renaming?.let { r ->
        NameDialog(tr(R.string.rename), tr(R.string.name), r.name, { renaming = null }) { c.savedRadios.rename(r.id, it); renaming = null }
    }
}
