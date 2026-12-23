package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Windows app's own strings follow the phone's rule (app's PrismNameGuardTest): "Prism" alone is the family of apps,
 * this app is "Prism Music". The same list of exceptions: app/src/test/resources/name-kept.txt.
 */
class PrismNameGuardTest {
    private fun file(path: String) = listOf(File(path), File("desktop", path)).first { it.exists() }

    private val alone = Regex(
        """(?:(?<![A-Za-z0-9_./])|(?<=\\n))Prism(?![ -](?:Music|Canvas|Connect|Spatial|Blend|Rewind|Replay|Sample|Account|Home))(?!-%1\${'$'}s)""",
    )

    @Test fun noStringSaysPrismAloneUnlessItIsListed() {
        val kept = file("../app/src/test/resources/name-kept.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line -> line.split('\t').let { it[0] to (it[1].toIntOrNull() ?: Int.MAX_VALUE) } }
        val files = file("src/main/resources").listFiles { f -> f.name.startsWith("values") }.orEmpty()
            .map { File(it, "desktop_strings.xml") }.filter { it.isFile }
        assertTrue("English and the translations: ${files.size}", files.size >= 32)
        val bad = files.flatMap { f ->
            // Strings by their id; a plural's items by the plural's id.
            Regex("""<(string|plurals|string-array)\s+name="([^"]+)"[^>]*?(?<!/)>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(f.readText()).flatMap { m ->
                    val values = if (m.groupValues[1] == "string") listOf(m.groupValues[3])
                    else Regex("""<item\b[^>]*?(?<!/)>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[3]).map { it.groupValues[1] }.toList()
                    values.map { m.groupValues[2] to it }
                }
                .filter { (id, value) -> alone.findAll(value).count() > (kept[id] ?: 0) }
                .map { (id, value) -> "${f.parentFile.name} $id: $value" }.toList()
        }
        assertEquals("Say \"Prism Music\", or list the id in name-kept.txt with the reason", "", bad.joinToString("\n"))
    }
}
