package pl.godzinywyplaty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards locale parity for the AU-9/AU-10/AU-14 strings and the hardcoded-string removals. */
class ResourceParityTest {

    private val root: File = listOf(File("src/main"), File("app/src/main"))
        .firstOrNull { File(it, "res/values/strings_screens.xml").isFile }
        ?: error("cannot find app sources from ${File(".").absolutePath}")

    private val locales = listOf("values", "values-en", "values-uk", "values-ru")

    private fun stringMap(locale: String): Map<String, String> {
        val dir = File(root, "res/$locale")
        val files = dir.listFiles { f -> f.name.startsWith("strings") && f.name.endsWith(".xml") } ?: emptyArray()
        val out = LinkedHashMap<String, String>()
        for (file in files.sortedBy { it.name }) {
            Regex("""<string name="([^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(file.readText())
                .forEach { out[it.groupValues[1]] = it.groupValues[2] }
        }
        return out
    }

    @Test
    fun everyLocaleHasTheSameStringKeys() {
        val base = stringMap("values").keys - "app_name"
        for (locale in locales.drop(1)) {
            assertEquals("string keys in $locale", base, stringMap(locale).keys)
        }
    }

    @Test
    fun newAndReusedStringsExistInEveryLocale() {
        val required = listOf(
            "set_switch_on", "set_switch_off",
            "month_line_wage", "month_line_saturday", "month_line_overtime", "month_line_night",
            "month_line_overtime_bonus", "month_line_overtime_bonus_mixed", "month_line_sunday",
            "month_line_holiday",
            "acct_err_code", "acct_err_server", "acct_loading",
            "time_hours", "time_minutes", "set_lang_auto", "home_calc_error",
        )
        for (locale in locales) {
            val strings = stringMap(locale)
            for (key in required) {
                assertTrue("$locale missing $key", strings[key]?.isNotBlank() == true)
            }
        }
    }

    @Test
    fun formatSpecifiersMatchAcrossLocales() {
        val spec = Regex("""%(\d+\$)?[sd]""")
        val base = stringMap("values")
        for (locale in locales.drop(1)) {
            val strings = stringMap(locale)
            for ((key, value) in base) {
                if (key == "app_name") continue
                val expected = spec.findAll(value).map { it.value }.sorted().toList()
                val actual = spec.findAll(strings[key].orEmpty()).map { it.value }.sorted().toList()
                assertEquals("placeholders for $key in $locale", expected, actual)
            }
        }
    }

    @Test
    fun hardcodedTalkBackStringsAreGone() {
        val paper = File(root, "java/pl/godzinywyplaty/ui/components/Paper.kt").readText()
        val wheel = File(root, "java/pl/godzinywyplaty/ui/components/WheelTimePicker.kt").readText()
        val settings = File(root, "java/pl/godzinywyplaty/ui/screens/Settings.kt").readText()
        assertFalse(paper.contains("\"włączone\"") || paper.contains("\"wyłączone\""))
        assertFalse(wheel.contains("\"Godzina\"") || wheel.contains("\"Minuty\""))
        assertFalse(settings.contains("listOf(\"Auto\""))
    }

    @Test
    fun nightThemeOverridesWindowBackground() {
        val theme = File(root, "res/values-night/themes.xml")
        assertTrue("values-night/themes.xml missing", theme.isFile)
        val text = theme.readText()
        assertTrue(text.contains("android:windowBackground"))
        assertTrue(text.contains("#17181C"))
        assertTrue(text.contains("android:windowLightStatusBar\">false"))
        assertTrue(text.contains("android:windowLightNavigationBar\">false"))
    }

    @Test
    fun explicitOverrideThemesExistOutsideValuesNight() {
        val day = File(root, "res/values/themes.xml").readText()
        assertTrue(day.contains("name=\"Theme.App.Dark\""))
        assertTrue(day.contains("name=\"Theme.App.Light\""))
        assertFalse(File(root, "res/values-night/themes.xml").readText().contains("Theme.App.Dark"))
    }
}
