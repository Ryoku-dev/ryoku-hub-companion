package dev.ryoku.hub

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
}
