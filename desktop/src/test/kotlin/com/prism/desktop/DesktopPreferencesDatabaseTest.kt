package com.prism.desktop
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.*

class DesktopPreferencesDatabaseTest {
    @Test fun migrationAndRestartKeepAllSettingsAndOrderedLists() {
        val dir=Files.createTempDirectory("prism-desktop-prefs").toFile()
        try {
            val legacy=File(dir,"desktop.properties")
            val original=Properties().apply{setProperty("library","[\"a\",\"b\",\"a\"]");setProperty("favorites","[]");setProperty("glass_blur","0.2");setProperty("playlists","[]")}
            legacy.outputStream().use{original.store(it,null)}
            val bytes=legacy.readBytes()
            val db=DesktopPreferencesDatabase(File(dir,"prefs.sqlite3"));val loaded=db.initialize(legacy)
            assertEquals(original,loaded)
            db.writeBatch(mapOf("library" to "[\"b\"]","glass_blur" to "0.6"))
            val reopened=DesktopPreferencesDatabase(File(dir,"prefs.sqlite3")).initialize(legacy)
            assertEquals("[\"b\"]",reopened.getProperty("library"));assertEquals("0.6",reopened.getProperty("glass_blur"));assertEquals("[]",reopened.getProperty("favorites"))
            assertContentEquals(bytes,legacy.readBytes())
            assertFails{db.writeBatch(mapOf("glass_blur" to "0.8","library" to "invalid"))}
            assertEquals("0.6",db.initialize(legacy).getProperty("glass_blur"))
        }finally{dir.deleteRecursively()}
    }
}
