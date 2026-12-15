package dev.ryoku.hub.ui

import androidx.compose.ui.geometry.*
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class ScreenTouchTest {
    private val canvas = IntSize(1000,800)
    private val image = fit(canvas,2f)
    private val center = Offset(500f,400f)

    @Test fun fitUsesOnlyTheActualDisplay() {
        assertEquals(Size(1000f,500f),image)
        assertEquals(Size(400f,800f),fit(canvas,.5f))
        assertNull(Viewport().point(canvas,image,Offset(500f,100f),PointGesture.Click))
        val tap = Viewport().point(canvas,image,Offset(250f,525f),PointGesture.Click)
        assertEquals(PadEvent.Point(16384,49151,PointGesture.Click),tap)
    }

    @Test fun pinchPreservesThePixelUnderTheFingers() {
        val focus = Offset(380f,345f)
        val zoom = Viewport().transform(canvas,image,focus,Offset.Zero,2f)
        assertEquals(Viewport().point(canvas,image,focus,PointGesture.Right),
            zoom.point(canvas,image,focus,PointGesture.Right))
        val moved = zoom.transform(canvas,image,center,Offset(9999f,-9999f),1f)
        assertEquals(Offset(500f,-100f),moved.offset)
        assertEquals(Viewport(),moved.transform(canvas,image,center,Offset.Zero,.1f))
    }

    @Test fun dragClampsAtBoundsAndScaleIsLimited() {
        val drag = Viewport().point(canvas,image,Offset(-33f,750f),PointGesture.Drag,true)
        assertEquals(PadEvent.Point(0,65535,PointGesture.Drag),drag)
        assertEquals(5f,Viewport().transform(canvas,image,center,Offset.Zero,40f).scale)
    }

    @Test fun twoFingerTapScrollAndPinchHaveDistinctThresholds() {
        assertEquals(MultiAction.Undecided,decideTwo(2f,6f,8f))
        assertEquals(MultiAction.Zoom,decideTwo(-14f,6f,8f))
        assertEquals(MultiAction.Scroll,decideTwo(11f,22f,8f))
    }
}
