package com.example

import com.example.data.VisualContentAnalyzer
import com.example.data.VisualExposureLevel
import com.example.data.VisualSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualContentAnalyzerTest {

    @Test
    fun solidDarkUi_returnsNone() {
        val w = 240
        val h = 400
        val pixels = IntArray(w * h) { 0xFF101824.toInt() }

        val result = VisualContentAnalyzer.analyzePixels(
            pixels = pixels,
            width = w,
            height = h,
            sensitivity = VisualSensitivity.STRICT
        )

        assertEquals(VisualExposureLevel.NONE, result.level)
        assertTrue(result.regions.isEmpty())
    }

    @Test
    fun flatSolidWarmUiCard_rejectedAsNonOrganic_returnsNone() {
        val w = 240
        val h = 400
        // Uniform color with zero luminance shading across cells should not trigger skin cluster
        val flatWarmColor = (0xFF shl 24) or (210 shl 16) or (155 shl 8) or 120
        val pixels = IntArray(w * h) { flatWarmColor }

        val result = VisualContentAnalyzer.analyzePixels(
            pixels = pixels,
            width = w,
            height = h,
            sensitivity = VisualSensitivity.BALANCED
        )

        assertEquals(VisualExposureLevel.NONE, result.level)
        assertTrue(result.regions.isEmpty())
    }

    @Test
    fun moderateClusteredSkinRegion_returnsSemiNudeWithBlurRegions() {
        val w = 240
        val h = 400
        val pixels = IntArray(w * h) { 0xFF0E1622.toInt() }

        // Cols 2..7 (x: 40..159), Rows 5..11 (y: 100..239) -> 42 grid cells out of 240 (~17.5%)
        paintTexturedSkinRegion(
            pixels = pixels,
            width = w,
            left = 40,
            top = 100,
            right = 160,
            bottom = 240
        )

        val result = VisualContentAnalyzer.analyzePixels(
            pixels = pixels,
            width = w,
            height = h,
            sensitivity = VisualSensitivity.BALANCED
        )

        assertEquals(VisualExposureLevel.SEMI_NUDE, result.level)
        assertTrue(result.regions.isNotEmpty())
    }

    @Test
    fun largeContiguousSkinRegion_returnsNudeWithBlurRegions() {
        val w = 240
        val h = 400
        val pixels = IntArray(w * h) { 0xFF0E1622.toInt() }

        // Cols 1..10 (x: 20..219), Rows 3..14 (y: 60..299) -> 120 grid cells out of 240 (50%)
        paintTexturedSkinRegion(
            pixels = pixels,
            width = w,
            left = 20,
            top = 60,
            right = 220,
            bottom = 300
        )

        val result = VisualContentAnalyzer.analyzePixels(
            pixels = pixels,
            width = w,
            height = h,
            sensitivity = VisualSensitivity.BALANCED
        )

        assertEquals(VisualExposureLevel.NUDE, result.level)
        assertTrue(result.regions.isNotEmpty())
        assertTrue(result.exposureScore >= 0.27f)
    }

    private fun paintTexturedSkinRegion(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) {
        for (y in top until bottom) {
            for (x in left until right) {
                val delta = ((x + y) % 16) - 8
                val r = (210 + delta).coerceIn(0, 255)
                val g = (155 + delta).coerceIn(0, 255)
                val b = (120 + delta).coerceIn(0, 255)
                pixels[y * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
}
