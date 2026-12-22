package desktop.ui.offline

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.prism.music.R
import com.prism.music.tr
import desktop.offline.LocalLibrary
import desktop.ui.theme.PrismDesktopTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Local files asks about a picked folder off the UI thread: a sleeping network drive can't hold the window. */
@OptIn(ExperimentalTestApi::class)
class LocalFoldersUiTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() = scope.cancel()

    @Test fun aFolderIsAskedAboutOffTheUiThread() {
        val lib = LocalLibrary(tmp.newFolder("data"), scope, watch = false)
        val away = File(tmp.root, "away").absolutePath
        lib.addFolder(File(away))
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        rule.setContent {
            PrismDesktopTheme {
                LocalFilesScreen(lib, onPlaySongs = { _, _ -> }, rescan = {}, isFolder = { asked += Thread.currentThread().name; false })
            }
        }
        val gone = tr(R.string.this_folder_is_gone)
        rule.waitUntil(10_000) { rule.onAllNodesWithText(gone, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("asked from $asked", asked.isNotEmpty() && asked.all { it.startsWith("DefaultDispatcher") })
        lib.close()
    }
}
