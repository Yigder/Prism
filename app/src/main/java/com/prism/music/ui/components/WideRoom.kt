package com.prism.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.ui.theme.WindowLayout

/**
 * Whether a page [room] wide (its own width, without the tab rail) has room to set things beside each other (1.9.2):
 * not on a phone turned on its side, and never with Phone chosen.
 */
fun WindowLayout.wideRoom(room: Dp): Boolean = choice != LayoutChoice.PHONE && !shortLandscape && room >= 840.dp

/**
 * [list] one to a row, or with [two] columns two to a row, read left to right and then down (1.9.2). A row is keyed by
 * its first, so only the rows that show are built.
 */
fun <T> LazyListScope.columns(list: List<T>, two: Boolean, key: (Int, T) -> Any, row: @Composable (Int, T) -> Unit) {
    if (!two) items(list.size, key = { key(it, list[it]) }) { row(it, list[it]) }
    else items((list.size + 1) / 2, key = { key(it * 2, list[it * 2]) }) { line ->
        Row {
            for (i in line * 2..line * 2 + 1) Box(Modifier.weight(1f)) { list.getOrNull(i)?.let { row(i, it) } }
        }
    }
}
