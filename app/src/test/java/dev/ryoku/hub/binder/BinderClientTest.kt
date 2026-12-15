package dev.ryoku.hub.binder

import dev.ryoku.hub.link.LinkException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class BinderClientTest {
    private fun entry(id: String) = JSONObject().put("id",id).put("name","Asahi")
        .put("verified",true).put("added","2026-12-15T03:52:29Z")

    @Test fun readCollectedCard() {
        val item = entry("0123456789abcdef").entry()
        assertEquals("Asahi",item.name)
        assertTrue(item.verified)
        val local = Instant.parse("2026-12-15T03:52:29Z").atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(local),item.added)
    }

    @Test fun rejectUnknownCardKeys() {
        for (id in listOf("own","../../f/anything","0123456789abcdEF","abc"))
            assertThrows(LinkException::class.java) { entry(id).entry() }
    }

    @Test fun boundImagesWithoutChangingTheirBytes() {
        val bytes = ByteArray(90010) { it.toByte() }
        assertArrayEquals(bytes,bytes.inputStream().cardBytes())
        assertThrows(LinkException::class.java) { ByteArray(0).inputStream().cardBytes() }
        assertThrows(LinkException::class.java) { ByteArray(cardLimit + 1).inputStream().cardBytes() }
    }
}
