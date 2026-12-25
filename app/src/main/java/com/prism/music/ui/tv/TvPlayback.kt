package com.prism.music.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.prism.music.R
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.SettingsRepository
import com.prism.music.playback.PlayerConnection
import com.prism.music.playback.sleepMinutesLeft
import com.prism.music.tr
import com.prism.music.trp
import com.prism.music.ui.screens.QueueEnd
import com.prism.music.ui.screens.SoundChoices
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.delay

/*
 * 1.9.2 TV3: what the engine already had and the TV had no control for: the sleep timer, Autoplay (the phone's "When
 * the queue ends"), Mono sound, and translation only. Same stored settings, engine calls and words as the phone.
 */

/** The sleep timer's lengths on the TV, in minutes. */
internal val TV_SLEEP_MINUTES = listOf(15, 30, 45, 60)

/** What the sleep timer says while it runs (the phone's words), or null while it's off. */
internal fun tvSleepStatus(at: Long, endOfSong: Boolean, songs: Int, now: Long): String? = when {
    endOfSong -> tr(R.string.stops_when_this_song_ends)
    songs > 0 -> trp(R.plurals.n_songs_left, songs, songs)
    at > 0 -> tr(R.string.stops_in_min, sleepMinutesLeft(at, now))
    else -> null
}

/** [tvSleepStatus] of the player's own timer, kept current while it runs. */
@Composable
internal fun rememberTvSleep(): String? {
    val pc = LocalContainer.current.player
    val at by pc.sleepAt.collectAsState()
    val endOfSong by pc.sleepEndOfSong.collectAsState()
    val songs by pc.sleepSongs.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(at) { while (at > 0) { delay(5_000); tick++ } }
    tick
    return tvSleepStatus(at, endOfSong, songs, System.currentTimeMillis())
}

/** Off, 15 to 60 minutes, end of song: on the player's one timer. One counting down ([left], what it says) comes first, and is kept. */
internal fun tvSleepChoices(pc: PlayerConnection, left: String?): List<Pair<String, () -> Unit>> = buildList {
    if (left != null) add(left to {})
    add(tr(R.string.off) to { pc.setSleepTimer(0) })
    for (m in TV_SLEEP_MINUTES) add(tr(R.string.min, m) to { pc.setSleepTimer(m) })
    add(tr(R.string.end_of_song) to { pc.setSleepEndOfSong(true) })
}

/** What a timer counting down says (its length isn't one of the choices any more, only the time left is known), or null. */
internal fun tvSleepLeft(pc: PlayerConnection): String? =
    tvSleepStatus(pc.sleepAt.value, endOfSong = false, pc.sleepSongs.value, System.currentTimeMillis()).takeIf { !pc.sleepEndOfSong.value }

/** The choice to check, with the same [left] as [tvSleepChoices]: never none, or the list would open on Off and one OK stop the timer. */
internal fun tvSleepPicked(pc: PlayerConnection, left: String?): String =
    if (pc.sleepEndOfSong.value) tr(R.string.end_of_song) else left ?: tr(R.string.off)

/** Sleep timer under the TV's Sound settings; [status] from [rememberTvSleep]. */
internal fun tvSleepRow(pc: PlayerConnection, status: String?): TvSettingRow {
    val left = tvSleepLeft(pc)
    return TvSettingRow(
        TvSetting(tr(R.string.sleep_timer), status ?: tr(R.string.off)),
        TvSettingAction.Choose(tvSleepChoices(pc, left), picked = tvSleepPicked(pc, left)),
    )
}

/** Autoplay on the TV: the phone's "When the queue ends", on the same two stored settings. */
internal fun tvQueueEndRow(s: AppSettings, prefs: SettingsRepository): TvSettingRow = TvSettingRow(
    TvSetting(tr(R.string.when_the_queue_ends), SoundChoices.queueEnd(s).label, info = tr(R.string.when_the_queue_ends_info)),
    TvSettingAction.Choose(QueueEnd.entries.map { q -> q.label to { SoundChoices.setQueueEnd(prefs, q) } }),
)

/** Mono sound, with the phone's rule said under it: Prism Spatial is off while it's on. */
internal fun tvMonoRow(s: AppSettings, prefs: SettingsRepository): TvSettingRow {
    val on = s.sound.monoSound
    return TvSettingRow(
        TvSetting(
            tr(R.string.mono_sound),
            if (on) "${tr(R.string.prism_spatial)}: ${tr(R.string.off_while_mono_sound_is_on)}" else null,
            on = on,
            info = tr(R.string.mono_sound_info),
        ),
        TvSettingAction.Flip({ prefs.setMonoSound(it) }, on),
    )
}

/**
 * The player's and the video's ⋯: the song's actions ([songActions]), the sleep timer, whose choices take the panel's
 * place (Back returns to the actions, on Sleep timer), and Black screen.
 */
@Composable
internal fun BoxScope.TvMorePanel(nav: TvNav, song: Song?, singReady: Boolean, close: () -> Unit) {
    val c = LocalContainer.current
    val status = rememberTvSleep()
    val playAsked by c.player.playAsked.collectAsState()
    val isPlaying by c.player.isPlaying.collectAsState()
    var sleeping by remember { mutableStateOf(false) }
    val panel = LocalTvScreen.current
    if (sleeping) {
        val screen = "$panel/sleep"
        val memory = LocalTvFocusMemory.current
        remember(screen) { memory.openingAnew(screen); true }
        val leave: () -> Unit = { memory.opening(panel); sleeping = false }
        BackHandler { leave() }
        CompositionLocalProvider(LocalTvScreen provides screen) {
            val left = tvSleepLeft(c.player)
            val choices = tvSleepChoices(c.player, left).map { (label, pick) -> label to { pick(); leave() } }
            TvActionPanel(tr(R.string.sleep_timer), tvChoices(tvSleepPicked(c.player, left), choices))
        }
    } else {
        val sleep = TvAction(
            if (status == null) tr(R.string.sleep_timer) else "${tr(R.string.sleep_timer)} \u00B7 $status",
            PrismIcons.Moon,
        ) { sleeping = true }
        // #636: the screen black at once, the music on. Not while paused (it would come straight back).
        val black = if (!playAsked && !isPlaying) emptyList() else listOf(
            TvAction(tr(R.string.tv_black_screen), PrismIcons.Hidden) { close(); Idle.blackOut() },
        )
        TvActionPanel(song?.title ?: "", songActions(c, nav, song, singReady, close) + sleep + black)
    }
}
