package com.prism.music.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.prism.music.R
import com.prism.music.container
import com.prism.music.data.model.Song
import com.prism.music.trp
import java.util.concurrent.TimeUnit

/**
 * Looks for new episodes of the shows switched on, every six hours, and only while there is one: no job of Prism's ran
 * often enough (Release Radar is every three days).
 */
class EpisodeAlertsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (c.network.isOfflineMode()) return Result.success()
        val alerts = c.episodeAlerts
        val news = EpisodeAlertRules.check(
            shows = alerts.shows.value,
            now = System.currentTimeMillis(),
            dated = { it.startsWith(Song.RSS_PREFIX) },
            fetch = { id ->
                if (id.startsWith(Song.RSS_PREFIX)) {
                    if (c.rssPodcasts.show(id) == null) null
                    // The feed's own refresh (it asks only for what changed, and checks the address), keeping what's half heard.
                    else c.rssPodcasts.refresh(id) { ep -> c.episodes.positionOf(ep) > 0 || c.player.currentSong.value?.id == ep }
                        ?.episodes?.map { ListedEpisode(it.id, it.title, it.publishedAt) }
                } else c.ytm.podcast(id).episodes.map { ListedEpisode(it.song.id, it.song.title) }
            },
            store = alerts::looked,
            forget = alerts::turnOff,
        )
        EpisodeAlertRules.notice(news) { trp(R.plurals.n_new_episodes, it) }?.let {
            Notifications.post(applicationContext, Notifications.NEW_EPISODES, NOTIFICATION_ID, it.title, it.text, it.link)
        }
        return Result.success()
    }

    companion object {
        private const val NOTIFICATION_ID = 4102
        private const val NAME = "episode_alerts"

        fun request(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<EpisodeAlertsWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()

        /** The job is there while a show is on, and gone while none is. */
        fun schedule(context: Context, anyOn: Boolean, manager: () -> WorkManager = { WorkManager.getInstance(context) }) {
            runCatching {
                if (anyOn) manager().enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request())
                else manager().cancelUniqueWork(NAME)
            }
        }
    }
}
