package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import java.nio.charset.CharacterCodingException
import org.junit.Assert.*
import org.junit.Test

class ComposerMediaTest {
    private val photo=Attachment("photo.jpg","image/jpeg","AA==",null)
    private val doc=Attachment("build.txt","text/plain","",null,"Run the checks\n\nThen report back.")

    @Test fun onlyTextIsAppendedToTheDraft() {
        assertEquals("",listOf(photo).withAttachments(""))
        assertEquals("Question",listOf(photo).withAttachments("Question"))
        assertEquals("[build.txt]\n"+doc.text,listOf(doc).withAttachments(""))
        assertEquals("Question\n\n[build.txt]\n"+doc.text,listOf(photo,doc).withAttachments("Question"))
        assertEquals("Question",emptyList<Attachment>().withAttachments("Question"))
    }

    @Test fun filenamesNeverExposeProviderPathsAndFitTheWireLimit() {
        assertEquals("report.md",attachmentName("/private/storage/report.md"))
        assertEquals("memo.txt",attachmentName("C:\\docs\\me\u202emo.txt\r\n"))
        assertEquals("Shared file",attachmentName("../"))
        val name=attachmentName("界".repeat(59)+"🌐.png")
        assertFalse(name.last().isHighSurrogate())
        assertTrue((name+".webp").toByteArray().size<=200)
    }

    @Test fun binaryInvalidAndOversizeTextAreRejectedWithoutSilentlyTruncating() {
        fun read(text:String)=text.byteInputStream().readAttachmentText()
        val max="界".repeat(12_000)
        assertEquals(max,read("\uFEFF"+max))
        assertThrows(LinkException::class.java) { read(max+"x") }
        assertThrows(LinkException::class.java) { read(" \t\n") }
        assertThrows(LinkException::class.java) { read("header\u0000binary") }
        assertThrows(CharacterCodingException::class.java) { byteArrayOf(-1,0).inputStream().readAttachmentText() }
        assertEquals(doc.text,read(doc.text))
    }

    @Test fun imageAndTextLimitsAreCheckedAcrossPickerResults() {
        val photos=listOf(photo).adding(photo.copy(name="another.jpg"))
        assertEquals(2,photos.size)
        assertThrows(LinkException::class.java) { photos.adding(photo.copy(name="third.jpg")) }
        assertThrows(LinkException::class.java) { listOf(doc).adding(doc) }
        val full=photos.adding(doc.copy(text="a".repeat(12_000)))
        assertThrows(LinkException::class.java) { full.adding(doc) }
    }

    // A turn taken back out of the queue goes before what was picked since. Nothing is dropped to fit: the
    // send says there are too many, and the person chooses which one goes.
    @Test fun returnedFilesKeepTheirPlaceAndNoneIsLost() {
        val other=photo.copy(name="note.txt",mime="text/plain",data="",text="Notes here")
        assertEquals(listOf("photo.jpg","note.txt"), listOf(photo).returned(listOf(other)).map { it.name })
        assertEquals(listOf("photo.jpg","another.jpg","third.jpg"),
            listOf(photo).returned(listOf(photo.copy(name="another.jpg"),photo.copy(name="third.jpg"))).map { it.name })
        assertEquals(listOf("photo.jpg","note.txt"), listOf(photo).returned(listOf(photo,other)).map { it.name })
    }
}
