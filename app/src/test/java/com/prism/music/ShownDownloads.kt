package com.prism.music

import com.prism.music.download.DownloadInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * [shown] as this phone's downloads, for a test that draws them. Set only on [AppContainer.downloadState], they went
 * away again whenever the repository's own first read ended a moment later (on a busy PC, in the whole run): so that
 * read is waited for, and the repository holds them itself.
 */
internal fun AppContainer.showDownloads(shown: Map<String, DownloadInfo>) {
    runBlocking { withTimeout(60_000) { downloads.firstRead.join() } }
    @Suppress("UNCHECKED_CAST")
    (downloads.javaClass.getDeclaredField("_media").apply { isAccessible = true }.get(downloads) as MutableStateFlow<Map<String, DownloadInfo>>).value = shown
    downloadState.value = shown
}
