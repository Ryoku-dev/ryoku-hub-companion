package dev.ryoku.hub.input

import dev.ryoku.hub.ui.PadEvent
import dev.ryoku.hub.ui.PadEvent.Gesture
import dev.ryoku.hub.ui.PointGesture
import org.junit.Assert.*
import org.junit.Test

class PadControllerTest {
    @Test fun deltasCombineWithoutCrossingActions() {
        val queue = PadQueue()
        queue.add(PadEvent.Motion(Gesture.Move,3,9))
        queue.add(PadEvent.Motion(Gesture.Move,4,-1))
        queue.add(PadEvent.Click(false))
        queue.add(PadEvent.Motion(Gesture.Move,1,0))
        queue.add(PadEvent.Motion(Gesture.Scroll,-1,10))
        queue.add(PadEvent.Motion(Gesture.Drag,-4,-2))
        queue.add(PadEvent.Release)
        assertEquals(PadEvent.Motion(Gesture.Move,7,8), queue.remove())
        assertEquals(PadEvent.Click(false), queue.remove())
        assertEquals(PadEvent.Motion(Gesture.Move,1,0),queue.remove())
        assertEquals(PadEvent.Motion(Gesture.Scroll,-1,10),queue.remove())
        assertEquals(PadEvent.Motion(Gesture.Drag,-4,-2),queue.remove())
        assertEquals(PadEvent.Release,queue.remove())
        assertNull(queue.remove())
    }

    @Test fun clampBurstsButKeepRelease() {
        val queue = PadQueue()
        repeat(1000) { queue.add(PadEvent.Motion(Gesture.Move,400,-400)) }
        assertEquals(PadEvent.Motion(Gesture.Move,2048,-2048),queue.remove())
        repeat(12) { assertTrue(queue.add(PadEvent.Click(false))) }
        assertFalse(queue.add(PadEvent.Click(true)))
        assertTrue(queue.add(PadEvent.Release))
        repeat(12) { queue.remove() }
        assertEquals(PadEvent.Release,queue.remove())
    }

    @Test fun directMotionKeepsLatestPositionAndEveryClick() {
        val queue = PadQueue()
        for (gesture in listOf(PointGesture.Move,PointGesture.Drag)) {
            repeat(1000) { queue.add(PadEvent.Point(it,2*it,gesture)) }
        }
        queue.add(PadEvent.Release)
        val click = PadEvent.Point(1,2,PointGesture.Click)
        repeat(2) { queue.add(click) }
        assertEquals(PadEvent.Point(999,1998,PointGesture.Move),queue.remove())
        assertEquals(PadEvent.Point(999,1998,PointGesture.Drag),queue.remove())
        assertEquals(PadEvent.Release,queue.remove())
        repeat(2) { assertEquals(click,queue.remove()) }
        assertNull(queue.remove())
    }

    @Test fun directCoordinatesCoverTheWholeScreen() {
        val data = PadEvent.Point(-10,66000,PointGesture.Right).body()
        assertEquals("point-right",data.getString("action"))
        assertEquals(0,data.getInt("x"))
        assertEquals(65535,data.getInt("y"))
    }

    @Test fun encodeOnlyExpectedFields() {
        assertEquals("right",PadEvent.Click(true).body().getString("action"))
        assertEquals("drag",PadEvent.Motion(Gesture.Drag,0,0).body().getString("action"))
        assertEquals("東京",PadEvent.Type("東京").body().getString("text"))
        assertEquals("Return",PadEvent.Key("Return").body().getString("key"))
    }
}
