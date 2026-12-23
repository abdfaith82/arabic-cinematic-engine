package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OwnModelsTest {
    @Test fun g2pBasicArabic() {
        val ph = ArabicG2P.phonemes("سلام")
        assertEquals(listOf("s", "l", "aː", "m"), ph)
    }
    @Test fun g2pSunLetterAssimilation() {
        val ph = ArabicG2P.phonemes("الشمس")
        // a + ʃ (assimilated lam) + ʃ + m + s
        assertEquals("a", ph[0]); assertEquals("ʃ", ph[1]); assertEquals("ʃ", ph[2])
    }
    @Test fun g2pDiacriticsAndShadda() {
        val ph = ArabicG2P.phonemes("مُحَمَّد")
        assertTrue(ph.contains("u")); assertTrue(ph.count { it == "m" } >= 3)
    }
    @Test fun g2pDurationSane() {
        assertTrue(ArabicG2P.estimateSeconds("مرحبا بالعالم") > 0.5f)
    }
    @Test fun visemeLips() {
        val open = FaceRetarget.lipFromAudio(1f, "aː")
        val closed = FaceRetarget.lipFromAudio(1f, "m")
        val round = FaceRetarget.lipFromAudio(1f, "uː")
        assertTrue(open.jawOpen > closed.jawOpen)
        assertTrue(round.lipRound > open.lipRound)
    }
    @Test fun blinkCurve() {
        assertEquals(0f, FaceRetarget.blinkAt(2f), 0.001f)
        assertTrue(FaceRetarget.blinkAt(0.11f) > 0.9f)
    }
    @Test fun displaceBoundedAndDirectional() {
        val neutral = FaceRetarget.displace(0.5f, 0.92f, FaceExpression())
        val jaw = FaceRetarget.displace(0.5f, 0.92f, FaceExpression(jawOpen = 1f))
        assertTrue(jaw.second > neutral.second)
        val smile = FaceRetarget.displace(0.30f, 0.72f, FaceExpression(smile = 1f))
        val plain = FaceRetarget.displace(0.30f, 0.72f, FaceExpression())
        assertTrue(smile.second < plain.second)
        for (x in listOf(0f, 0.5f, 1f)) for (y in listOf(0f, 0.5f, 1f)) {
            val p = FaceRetarget.displace(x, y, FaceExpression(
                blinkL = 1f, jawOpen = 1f, headRoll = 25f, headYaw = 35f))
            assertTrue(abs(p.first - x) < 0.35f && abs(p.second - y) < 0.35f)
        }
    }
    @Test fun depthPost() {
        val n = DepthPost.normalize(floatArrayOf(0f, 5f, 10f))
        assertEquals(0f, n[0], 0.001f); assertEquals(1f, n[2], 0.001f)
        val mask = DepthPost.foregroundMask(floatArrayOf(0.1f, 0.9f))
        assertTrue(mask[0] < 0.1f && mask[1] > 0.9f)
        assertTrue(DepthPost.parallaxShift(1f, 20f, 1f) > 0f)
        assertTrue(DepthPost.parallaxShift(0f, 20f, 1f) < 0f)
        assertEquals(0f, DepthPost.focusBlurSigma(0.8f), 0.001f)
        assertTrue(DepthPost.focusBlurSigma(0.1f) > 2f)
    }
    @Test fun catalogHasThreeModels() {
        assertEquals(3, OwnModels.CATALOG.size)
        assertTrue(OwnModels.CATALOG.all { it.licence.isNotBlank() })
    }

    @Test fun bundledModelsHaveNoUnsupportedMobileOps() {
        // v1.6 shipped int8 depth with ConvInteger, which ONNX Runtime
        // Mobile cannot run (Abd phone screenshot). Guard every bundle.
        val banned = listOf("ConvInteger", "DynamicQuantizeLinear",
            "QLinearConv", "QLinearMatMul", "MatMulInteger",
            "QuantizeLinear", "DequantizeLinear")
        val dir = java.io.File("src/main/assets/ownmodels")
        assertTrue("ownmodels assets missing", dir.isDirectory)
        val models = dir.listFiles { f -> f.extension == "ort" }!!.toList()
        assertTrue(models.isNotEmpty())
        for (f in models) {
            val text = String(f.readBytes(), Charsets.ISO_8859_1)
            for (op in banned) assertTrue("${f.name} contains $op", op !in text)
        }
    }
}
