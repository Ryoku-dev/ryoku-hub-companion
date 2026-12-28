package dev.ryoku.hub

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TranslationsTest {
    @After fun english() = useTranslations(emptyMap())

    @Test fun phoneLanguagePicksTheCatalogue() {
        assertEquals("pt_BR", translationLanguage("pt"))
        assertEquals("de", translationLanguage("de"))
        assertEquals("it", translationLanguage("it"))
        assertNull(translationLanguage("en"))
        assertNull(translationLanguage("ja"))
    }

    @Test fun missingAndEmptyEntriesStayEnglish() {
        useTranslations(mapOf("Files" to "Файлы", "Kit" to "", "Files: %d" to "%d файлов"))
        assertEquals("Файлы", tr("Files"))
        assertEquals(" Файлы", tr(" Files"))
        assertEquals("Kit", tr("Kit"))
        assertEquals("Music", tr("Music"))
        assertEquals("3 файлов", trf("Files: %d", 3))
        assertEquals("b a 100%", trf("%2\$s %1\$s 100%%", "a", "b"))
        assertEquals("a %s", trf("%s %s", "a"))
    }

    @Test fun aNamedSenseShowsTheWordInEnglish() {
        assertEquals("Open", tr("Open\u0004state"))
        useTranslations(mapOf("Open" to "Abrir", "Open\u0004state" to "Abierto"))
        assertEquals("Abierto", tr("Open\u0004state"))
        assertEquals("Abrir", tr("Open"))
    }

    // What stands on the computer's Phone page and the settings page behind it. A text that names
    // anything else sends the reader to a button that is not there.
    private val onComputer = setOf("Phone", "Access", "Share", "Remote", "Tools", "Files", "Clipboard",
        "Card Binder", "RyoTunes library", "Desktop controls", "Desktop preview", "Share desktop",
        "Mirror phone", "Trackpad & keyboard", "Downloads", "Basic bot chat", "Ryoni workspace",
        "Ryoni approvals", "Ryoni while locked", "App updates", "Choose APK", "Send file", "Phone settings",
        "Unpair", "Allow controls while locked", "Local network", "Start sharing", "Show QR code",
        "Mirror screen", "Control phone with scrcpy", "Pair with code", "Manual setup")

    @Test fun textsNameOnlyWhatTheComputerShows() {
        val literal = Regex(""""((?:[^"\\\n]|\\.)*)"""")
        val texts = listOf("src/main/java", "../shared/src/commonMain/kotlin").flatMap { root ->
            File(root).walk().filter { it.extension == "kt" }
                .flatMap { file -> literal.findAll(file.readText()).map { it.groupValues[1] } }.toList()
        }
        val named = texts.filter { it.endsWith("\\u0004pc") }.map { it.removeSuffix("\\u0004pc") }.toSet()
        assertTrue("no names found", named.isNotEmpty())
        assertEquals(emptySet<String>(), named - onComputer)
        // A path typed by hand instead of taken from Pc.
        for (text in texts.filter { "Phone → " in it }) for (part in text.substringAfter("Phone → ").split(" → "))
            assertTrue(text, onComputer.any { part == it || Regex(Regex.escape(it) + "[ .,].*").matches(part) })
        for (language in listOf("de", "es", "fr", "hi", "it", "pt_BR", "ru")) {
            val catalogue = JSONObject(File("src/main/assets/i18n/$language.json").readText())
            assertEquals(language, emptyList<String>(), named.filter { catalogue.optString("$it\u0004pc").isEmpty() })
        }
    }

    // A sentence nobody translated shows up in English in the middle of a page. Single words are left out:
    // many are the same in another language, and a catalogue holds only what differs.
    @Test fun everySentenceIsInEveryCatalogue() {
        val said = Regex("""\btrf?\(\s*"((?:[^"\\\n]|\\.)*)"""")
        val texts = listOf("src/main/java", "../shared/src/commonMain/kotlin").flatMap { root ->
            File(root).walk().filter { it.extension == "kt" }
                .flatMap { file -> said.findAll(file.readText()).map { it.groupValues[1] } }.toList()
        }.map { JSONObject("""{"t":"${it.replace("\\$", "$")}"}""").getString("t").trim() }
            .filter { text -> text.split(" ").count { word -> word.any(Char::isLetter) && "%" !in word } >= 3 }.toSet()
        assertTrue("no sentences found", texts.size > 500)
        for (language in listOf("de", "es", "fr", "hi", "it", "pt_BR", "ru")) {
            val catalogue = JSONObject(File("src/main/assets/i18n/$language.json").readText())
            assertEquals(language, emptyList<String>(), texts.filter { catalogue.optString(it).isEmpty() })
        }
    }
}
