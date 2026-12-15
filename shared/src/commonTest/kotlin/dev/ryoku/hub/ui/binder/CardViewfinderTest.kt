package dev.ryoku.hub.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import kotlin.test.*

class CardViewfinderTest {
    @Test fun cardRulersStayWithinThePreview() {
        for (size in listOf(Size(960f,1280f),Size(1920f,2560f),Size(480f,480f))) {
            val guide = cardGuide(size)
            assertEquals(630f / 880f,guide.width / guide.height,.0001f)
            assertEquals(size.center.x,guide.center.x,.001f)
            assertEquals(size.center.y,guide.center.y,.001f)
            assertTrue(guide.left >= size.width * .05f)
            assertTrue(guide.top >= size.height * .05f)
            assertEquals(size.height * .86f,guide.height,.001f)
        }
    }
}
