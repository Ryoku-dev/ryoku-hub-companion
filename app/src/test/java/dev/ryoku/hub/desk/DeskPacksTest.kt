package dev.ryoku.hub.desk

import dev.ryoku.hub.ui.*
import org.junit.Assert.*
import org.junit.Test

class DeskPacksTest {
    private val layout = DeskPack("Studio", listOf("app:dev.ryoku.ryotunes.desktop","tool:mirror"),Design.Lithic,"#ab09ef",true)
    private val privateKeys = listOf("phone:com.example/com.example.Player","cmd:" + "aa".repeat(16))

    @Test fun localPinsArePrivateAndPortablePacksRetainOrderAndStyle() {
        val personal = layout.copy(pins = layout.pins + privateKeys)
        assertEquals(personal,decodePack(personal.encode(true),true))
        assertEquals(layout,decodePack(personal.encode()))
        assertFalse(personal.encode().contains("com.example"))
        assertFalse(personal.encode().contains("cmd:"))
    }

    @Test fun importsCannotInstallCommandsOrReferToPhoneComponents() {
        val invalid = privateKeys + listOf("tool:shell","app:-e.desktop","app:../app.desktop","app:/tmp/a.desktop","app:a\nb.desktop")
        for (key in invalid) {
            val text = layout.copy(pins = listOf(key)).encode(local = true)
            assertTrue(key, runCatching { decodePack(text) }.isFailure)
        }
        val json = org.json.JSONObject(layout.encode()).put("command","exit")
        assertTrue(runCatching { decodePack(json.toString()) }.isFailure)
    }

    @Test fun ambiguousAndInvalidLayoutsAreRejected() {
        val values = listOf(layout.copy(pins = layout.pins + layout.pins),layout.copy(accent = "red"),
            layout.copy(name = ""),layout.copy(pins = List(33) { "app:a$it.desktop" }))
        for (invalid in values) assertTrue(runCatching { decodePack(invalid.encode()) }.isFailure)
        assertTrue(runCatching { decodePack(layout.encode().replace("desk/1","desk/2")) }.isFailure)
    }
}
