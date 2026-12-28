package dev.ryoku.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackHandlerTest {
    // A reference to a local function equals the one of the last draw, so BackHandler keeps the old one
    // and Back acts on what was on the screen at first: one Back left a whole page from inside a file.
    @Test fun backHandlersTakeALambda() {
        val sources=listOf("src/main/java","../shared/src/commonMain/kotlin").flatMap {
            File(it).walk().filter { file -> file.extension=="kt" }.toList()
        }
        assertTrue(sources.size>50)
        val held=sources.flatMap { file -> file.readLines()
            .filter { "BackHandler(" in it && Regex("""[(,=]::\w""").containsMatchIn(it) }
            .map { "${file.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(),held)
    }
}
