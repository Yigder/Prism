package com.prism.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Prism" alone is the family of apps (owner, 2026-12-23): where a listener reads this app's name it says "Prism Music".
 * A string that says "Prism" alone needs a line with its reason in name-kept.txt. The same rule for the Windows app's own
 * strings is desktop's PrismNameGuardTest.
 */
class PrismNameGuardTest {
    /** id → how many lone "Prism" it may hold. */
    private val kept: Map<String, Int> = File("src/test/resources/name-kept.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { line -> line.split('\t').let { it[0] to (it[1].toIntOrNull() ?: Int.MAX_VALUE) } }

    // A word of its own (after "\n" too), not a feature's name ("Prism Canvas"), not the full name, not "Prism-1.9.2.apk".
    // Endings count: "Prismben" and "Prisms" are "Prism" alone.
    private val alone = Regex(
        """(?:(?<![A-Za-z0-9_./])|(?<=\\n))Prism(?![ -](?:Music|Canvas|Connect|Spatial|Blend|Rewind|Replay|Sample|Account|Home))(?!-%1\${'$'}s)""",
    )

    private fun strings(file: File): List<Pair<String, String>> {
        val text = file.readText()
        val single = Regex("""<string\s+name="([^"]+)"[^>]*?(?<!/)>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(text).map { it.groupValues[1] to it.groupValues[2] }
        val grouped = Regex("""<(plurals|string-array)\s+name="([^"]+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(text).flatMap { g ->
                Regex("""<item\b[^>]*?(?<!/)>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(g.groupValues[3]).map { g.groupValues[2] to it.groupValues[1] }
            }
        return (single + grouped).toList()
    }

    @Test fun noStringSaysPrismAloneUnlessItIsListed() {
        val files = File("src/main/res").listFiles { f -> f.name.startsWith("values") }.orEmpty()
            .map { File(it, "strings.xml") }.filter { it.isFile }
        assertTrue("English and the translations: ${files.size}", files.size >= 32)
        val bad = files.flatMap { f ->
            strings(f).filter { (id, value) -> alone.findAll(value).count() > (kept[id] ?: 0) }
                .map { (id, value) -> "${f.parentFile!!.name} $id: $value" }
        }
        assertEquals("Say \"Prism Music\", or list the id in name-kept.txt with the reason", "", bad.joinToString("\n"))
    }

    @Test fun theRuleSeesAPrismAlone() {
        fun count(s: String) = alone.findAll(s).count()
        assertEquals(1, count("Open Prism"))
        assertEquals(1, count("A Prismben"))
        assertEquals(1, count("One\\nPrism"))
        assertEquals(1, count("ב-Prism"))
        assertEquals(0, count("Open Prism Music, Prism Canvas and Prism-%1\$s.apk"))
        assertEquals(0, count("github.com/Yigder/Prism"))
    }
}
