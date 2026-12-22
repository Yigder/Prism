package desktop.offline

import desktop.data.backup.DesktopParts
import desktop.data.extras.SongExtrasSetup
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Downloads' covers: a folder of their own outside backups, cleared of the unused; the listener's own pictures stay. */
class DownloadCoversTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theyHaveAFolderOfTheirOwnThatNoBackupTakes() {
        assertNotEquals(SongExtrasSetup.COVERS, OfflineCovers.DIR)
        assertFalse(OfflineCovers.DIR in DesktopParts.OWN)
    }

    @Test fun onlyDownloadCoversLeaveTheSharedFolderAndOnlyUnusedOnesAreDeleted() {
        val shared = tmp.newFolder("covers")
        val own = tmp.newFolder(OfflineCovers.DIR)
        val used = "https://example.invalid/used=w544-h544"
        val unused = "https://example.invalid/removed=w544-h544"
        val mine = listOf("covers.json", "song_abc-1700000000000-1a2b3c4d.jpg", "picture.img", ".half.jpg.tmp")
        (mine + OfflineCovers.nameOf(used) + OfflineCovers.nameOf(unused)).forEach { File(shared, it).writeText(it) }
        val covers = OfflineCovers(own, OkHttpClient())

        covers.takeFrom(shared)
        assertEquals(mine.toSet(), shared.list()!!.toSet())
        covers.keepOnly { listOf(used, null) }
        assertEquals(listOf(OfflineCovers.nameOf(used)), own.list()!!.toList())
        assertEquals(mine.toSet(), shared.list()!!.toSet())
    }
}
