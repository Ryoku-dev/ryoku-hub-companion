package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import kotlin.test.*

class MarkdownTest {
    @Test fun codeRetainsWhitespaceAndStreamsBeforeClosingFence() {
        val sample="    echo '```'\n  echo hi  "
        val partial="Before\n````sh\n$sample"
        val code=MessageBlock.Code("sh",sample)
        assertEquals(code,messageBlocks(partial).last())
        val full=messageBlocks("$partial\n````\nAfter")
        assertEquals(listOf(MessageBlock.Body("Before"),code,MessageBlock.Body("After")),full)
        assertEquals(MessageBlock.Code("",""),messageBlocks("```").single())
    }

    @Test fun structuredBlocksAndTablePipes() {
        val blocks=messageBlocks("## Plan\n- **Ship**\n  2. Verify\n> Ready\n\n| Name | Result |\n| :--- | ---: |\n| a\\|b | `x|y` |")
        assertEquals(2,(blocks[0] as MessageBlock.Body).level)
        assertEquals("•",(blocks[1] as MessageBlock.Body).marker)
        assertEquals(MessageBlock.Body("Verify",marker="2.",indent=2),blocks[2])
        assertTrue((blocks[3] as MessageBlock.Body).quote)
        assertEquals(listOf("a|b","`x|y`"),(blocks[4] as MessageBlock.Table).rows.last())
        assertEquals(MessageBlock.Body("a | b\nnot | a table"),messageBlocks("a | b\nnot | a table").single())
    }

    @Test fun inlineFormattingUsesClickableHttpsOnly() {
        val line=prose("**Done** and *verified* `x` [Docs](https://example.org/guide) https://example.org. [file](file:///tmp/x)",
            Color.Cyan,Color.Gray)
        assertEquals("Done and verified x Docs https://example.org. [file](file:///tmp/x)",line.text)
        assertEquals(FontFamily.Monospace,line.spanStyles.last().item.fontFamily)
        val links=line.getLinkAnnotations(0,line.length)
        assertEquals(listOf("https://example.org/guide","https://example.org"),links.map { (it.item as LinkAnnotation.Url).url })
        for (url in listOf("file:///tmp/local","http://host","javascript:alert(1)","https://trusted@example.org",
            "https://host\\evil","https://bad path","https://host/\u202etest","https:///example.org")) assertFalse(webLink(url))
    }

    @Test fun longMessagesKeepTextWithABoundedLayout() {
        val blocks=messageBlocks((1..900).joinToString("\n") { "- item $it" })
        assertTrue(blocks.size<=162)
        assertTrue((blocks.last() as MessageBlock.Body).text.endsWith("item 900"))
    }
}
