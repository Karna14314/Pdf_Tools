package com.yourname.pdftoolkit.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfViewerPanMathTest {

    @Test
    fun verticalScreenDisplacement_matchesHorizontalPanAtAnyZoom() {
        for (scale in listOf(1.5f, 2f, 2.5f, 3f, 5f)) {
            val pan = -40f // drag up 40 screen px
            var scrolledLocalPx = 0f
            val offsetY = computeZoomedVerticalPan(
                panY = pan,
                scale = scale,
                currentOffsetY = 0f,
                containerHeight = 1000f,
                alreadyConsumedByChild = false,
                dispatchScrollDelta = { delta ->
                    scrolledLocalPx += delta
                    delta
                }
            )
            // Content moves by -scrolledLocalPx * scale + offsetY in screen space
            val verticalScreenDisplacement = -scrolledLocalPx * scale + offsetY
            assertEquals("Expected 1:1 H/V pan at scale=$scale", pan, verticalScreenDisplacement, 0.01f)
        }
    }

    @Test
    fun skipsDispatchWhenChildAlreadyConsumedGesture() {
        var dispatchCalls = 0
        val offsetY = computeZoomedVerticalPan(
            panY = -50f,
            scale = 2f,
            currentOffsetY = 0f,
            containerHeight = 1000f,
            alreadyConsumedByChild = true,
            dispatchScrollDelta = {
                dispatchCalls++
                it
            }
        )
        assertEquals(0, dispatchCalls)
        assertEquals(0f, offsetY, 0.001f)
    }

    @Test
    fun edgePan_compensatesUnconsumedDeltaAndUnwindsBeforeScrollingUp() {
        val scale = 2f
        val containerHeight = 1000f
        var scrollPos = 0f
        val maxScroll = 10f // local px

        // Drag up 50 screen px (needs 25 local px, list only allows 10 -> 15 local px = 30 screen px unconsumed)
        val afterHitBottom = computeZoomedVerticalPan(
            panY = -50f,
            scale = scale,
            currentOffsetY = 0f,
            containerHeight = containerHeight,
            alreadyConsumedByChild = false,
            dispatchScrollDelta = { delta ->
                val target = (scrollPos + delta).coerceIn(0f, maxScroll)
                val consumed = target - scrollPos
                scrollPos = target
                consumed
            }
        )
        assertEquals(10f, scrollPos, 0.001f)
        assertEquals(-30f, afterHitBottom, 0.01f)

        // Now drag back down 40 screen px: should unwind 30px of offsetY FIRST, then scroll back 10 screen px (5 local px)
        val afterDragDown = computeZoomedVerticalPan(
            panY = 40f,
            scale = scale,
            currentOffsetY = afterHitBottom,
            containerHeight = containerHeight,
            alreadyConsumedByChild = false,
            dispatchScrollDelta = { delta ->
                val target = (scrollPos + delta).coerceIn(0f, maxScroll)
                val consumed = target - scrollPos
                scrollPos = target
                consumed
            }
        )
        assertEquals(0f, afterDragDown, 0.01f)
        assertEquals(5f, scrollPos, 0.01f)
    }

    @Test
    fun clampsOffsetYWhenZoomingOut() {
        val offsetY = computeZoomedVerticalPan(
            panY = 0f,
            scale = 1.5f,
            currentOffsetY = -800f,
            containerHeight = 1000f, // minOffsetY = -500f
            alreadyConsumedByChild = false,
            dispatchScrollDelta = { 0f }
        )
        assertEquals(-500f, offsetY, 0.001f)
    }
}
