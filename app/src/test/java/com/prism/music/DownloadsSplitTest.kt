package com.prism.music

import androidx.media3.exoplayer.offline.Download
import com.prism.music.download.DownloadInfo
import com.prism.music.ui.screens.downloadsSplit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** F5 (#870): Manage downloads says which downloads are yours and which Smart Downloads added. */
@RunWith(RobolectricTestRunner::class)
class DownloadsSplitTest {
    private fun done(mb: Int) = DownloadInfo(null, Download.STATE_COMPLETED, 100f, mb * 1_048_576L)

    @Test fun splitsByWhoAdded() {
        val all = mapOf("a" to done(4), "b" to done(6), "c" to done(5), "d" to DownloadInfo(null, Download.STATE_DOWNLOADING, 1f, 9L))
        assertEquals(
            "Your downloads: 2 (10 MB). Added by Smart Downloads: 1 (5 MB). Only Smart Downloads’ songs count toward its space.",
            downloadsSplit(all, setOf("c", "d", "gone")),
        )
        assertNull("nothing to tell apart", downloadsSplit(all, emptySet()))
    }
}
