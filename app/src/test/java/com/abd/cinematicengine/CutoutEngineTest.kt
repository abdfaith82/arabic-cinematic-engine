package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoutEngineTest {

    /** Person-like shape: body block + hat protrusion, sea/boat clutter aside. */
    private fun marinaMask(w: Int = 60, h: Int = 60): FloatArray {
        val conf = FloatArray(w * h) { 0.02f }
        fun fill(x0: Int, x1: Int, y0: Int, y1: Int, v: Float) {
            for (y in y0..y1) for (x in x0..x1) conf[y * w + x] = v
        }
        fill(22, 38, 20, 55, 0.97f)      // body/shirt
        fill(24, 36, 10, 19, 0.95f)      // head
        fill(18, 42, 7, 9, 0.93f)        // hat brim protrusion
        fill(46, 56, 30, 38, 0.9f)       // boat clutter (separate component)
        fill(2, 10, 45, 52, 0.88f)       // sea clutter
        conf[30 * w + 30] = 0.05f        // hole inside shirt
        return conf
    }

    @Test fun largestSubjectKeepsHatAndDropsBoats() {
        val w = 60; val h = 60
        val alpha = MaskOps.refine(marinaMask(w, h), w, h, largestOnly = true)
        assertTrue("hat kept", alpha[8 * w + 20] > 0.7f)
        assertTrue("body kept", alpha[40 * w + 30] > 0.7f)
        assertEquals("boat dropped", 0f, alpha[34 * w + 50], 0.01f)
        assertEquals("sea dropped", 0f, alpha[48 * w + 5], 0.01f)
    }

    @Test fun holeFillClosesShirtHole() {
        val w = 60; val h = 60
        val alpha = MaskOps.refine(marinaMask(w, h), w, h, holeFill = true)
        assertTrue(alpha[30 * w + 30] > 0.7f)
    }

    @Test fun thresholdControlsEdge() {
        val conf = FloatArray(100) { 0.45f }
        val low = MaskOps.refine(conf, 10, 10, threshold = 0.3f, feather = 0,
            holeFill = false, largestOnly = false)
        val high = MaskOps.refine(conf, 10, 10, threshold = 0.7f, feather = 0,
            holeFill = false, largestOnly = false)
        assertTrue(low[55] > 0.8f)
        assertTrue(high[55] < 0.2f)
    }

    @Test fun erodeShrinksAndDilateGrows() {
        val w = 20; val h = 20
        val conf = FloatArray(w * h) { 0f }
        for (y in 5..14) for (x in 5..14) conf[y * w + x] = 0.99f
        val eroded = MaskOps.refine(conf, w, h, feather = 0, edgeAdjust = -2)
        val dilated = MaskOps.refine(conf, w, h, feather = 0, edgeAdjust = 2)
        assertEquals(0f, eroded[5 * w + 5], 0.01f)
        assertTrue(dilated[3 * w + 10] > 0.7f)
        assertTrue(eroded[10 * w + 10] > 0.7f)
    }

    @Test fun featherSoftensEdge() {
        val w = 20; val h = 20
        val conf = FloatArray(w * h) { if (it % w < 10) 0.99f else 0.01f }
        val alpha = MaskOps.refine(conf, w, h, feather = 3, holeFill = false,
            largestOnly = false)
        val edge = alpha[10 * w + 10]
        assertTrue("edge is partial: $edge", edge in 0.05f..0.95f)
    }

    @Test fun brushEraseAndRestore() {
        val w = 30; val h = 30
        val alpha = FloatArray(w * h) { 1f }
        val erased = MaskOps.brush(alpha, w, h, 15f, 15f, 6f, restore = false)
        assertTrue(erased[15 * w + 15] < 0.1f)
        assertTrue(erased[0] > 0.9f)
        val restored = MaskOps.brush(erased, w, h, 15f, 15f, 6f, restore = true)
        assertTrue(restored[15 * w + 15] > 0.9f)
    }

    @Test fun resampleKeepsShape() {
        val small = FloatArray(4) { it / 3f }
        val big = MaskOps.resample(small, 2, 2, 8, 8)
        assertEquals(64, big.size)
        assertEquals(0f, big[0], 0.01f)
        assertEquals(1f, big[63], 0.01f)
    }
}
