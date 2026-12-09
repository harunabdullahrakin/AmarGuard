package com.example.data

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class VisualExposureLevel {
    NONE,
    SEMI_NUDE,
    NUDE
}

data class NormalizedBlurBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun toScreenRect(screenWidth: Int, screenHeight: Int): Rect {
        return Rect(
            (left * screenWidth).toInt().coerceIn(0, screenWidth),
            (top * screenHeight).toInt().coerceIn(0, screenHeight),
            (right * screenWidth).toInt().coerceIn(0, screenWidth),
            (bottom * screenHeight).toInt().coerceIn(0, screenHeight)
        )
    }
}

data class VisualDetectionResult(
    val level: VisualExposureLevel,
    val exposureScore: Float,
    val regions: List<NormalizedBlurBox>
)

object VisualContentAnalyzer {

    private const val GRID_COLS = 12
    private const val GRID_ROWS = 20

    fun analyzeBitmap(
        bitmap: Bitmap,
        sensitivity: VisualSensitivity
    ): VisualDetectionResult {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) {
            return VisualDetectionResult(VisualExposureLevel.NONE, 0f, emptyList())
        }
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return analyzePixels(pixels, w, h, sensitivity)
    }

    fun analyzePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        sensitivity: VisualSensitivity
    ): VisualDetectionResult {
        if (width < 24 || height < 24 || pixels.size < width * height) {
            return VisualDetectionResult(VisualExposureLevel.NONE, 0f, emptyList())
        }

        val skinGrid = BooleanArray(GRID_COLS * GRID_ROWS)
        val cellW = max(1, width / GRID_COLS)
        val cellH = max(1, height / GRID_ROWS)

        var totalSkinPixels = 0
        val sampledTopStart = (height * 0.06f).toInt() // Ignore top status bar strip

        for (row in 0 until GRID_ROWS) {
            val yStart = max(sampledTopStart, row * cellH)
            val yEnd = min(height, (row + 1) * cellH)
            if (yStart >= yEnd) continue

            for (col in 0 until GRID_COLS) {
                val xStart = col * cellW
                val xEnd = min(width, (col + 1) * cellW)
                if (xStart >= xEnd) continue

                var skinCount = 0
                var count = 0
                var minLum = 255
                var maxLum = 0

                var y = yStart
                while (y < yEnd) {
                    val rowOffset = y * width
                    var x = xStart
                    while (x < xEnd) {
                        val argb = pixels[rowOffset + x]
                        val r = (argb ushr 16) and 0xFF
                        val g = (argb ushr 8) and 0xFF
                        val b = argb and 0xFF
                        val lum = (77 * r + 150 * g + 29 * b) ushr 8
                        if (lum < minLum) minLum = lum
                        if (lum > maxLum) maxLum = lum

                        if (isSkinPixel(r, g, b)) {
                            skinCount++
                        }
                        count++
                        x += 2
                    }
                    y += 2
                }

                totalSkinPixels += skinCount
                if (count > 0) {
                    val ratio = skinCount.toFloat() / count.toFloat()
                    val lumContrast = maxLum - minLum
                    // Reject completely flat solid-color UI cards (contrast < 4) unless deep uniform skin cluster
                    val hasOrganicShading = lumContrast >= 4
                    if (ratio >= 0.50f && hasOrganicShading) {
                        skinGrid[row * GRID_COLS + col] = true
                    }
                }
            }
        }

        // Connected-component clustering across grid cells (4-neighbor)
        val visited = BooleanArray(GRID_COLS * GRID_ROWS)
        val clusters = ArrayList<NormalizedBlurBox>()
        var largestClusterCells = 0
        var activeClusterCells = 0

        for (idx in skinGrid.indices) {
            if (!skinGrid[idx] || visited[idx]) continue
            val queue = ArrayDeque<Int>()
            queue.add(idx)
            visited[idx] = true

            var minC = GRID_COLS
            var maxC = 0
            var minR = GRID_ROWS
            var maxR = 0
            var cellCount = 0

            while (queue.isNotEmpty()) {
                val curr = queue.removeFirst()
                val r = curr / GRID_COLS
                val c = curr % GRID_COLS
                cellCount++
                if (c < minC) minC = c
                if (c > maxC) maxC = c
                if (r < minR) minR = r
                if (r > maxR) maxR = r

                val neighbors = intArrayOf(
                    if (r > 0) (r - 1) * GRID_COLS + c else -1,
                    if (r < GRID_ROWS - 1) (r + 1) * GRID_COLS + c else -1,
                    if (c > 0) r * GRID_COLS + (c - 1) else -1,
                    if (c < GRID_COLS - 1) r * GRID_COLS + (c + 1) else -1
                )
                for (n in neighbors) {
                    if (n >= 0 && skinGrid[n] && !visited[n]) {
                        visited[n] = true
                        queue.add(n)
                    }
                }
            }

            // Ignore tiny isolated skin patches (small icons, thumbnails, faces <= 3 cells)
            if (cellCount >= 4) {
                activeClusterCells += cellCount
                if (cellCount > largestClusterCells) {
                    largestClusterCells = cellCount
                }
                val padX = 0.02f
                val padY = 0.015f
                clusters.add(
                    NormalizedBlurBox(
                        left = ((minC.toFloat() / GRID_COLS) - padX).coerceIn(0f, 1f),
                        top = ((minR.toFloat() / GRID_ROWS) - padY).coerceIn(0f, 1f),
                        right = (((maxC + 1).toFloat() / GRID_COLS) + padX).coerceIn(0f, 1f),
                        bottom = (((maxR + 1).toFloat() / GRID_ROWS) + padY).coerceIn(0f, 1f)
                    )
                )
            }
        }

        val totalCells = (GRID_COLS * GRID_ROWS).toFloat()
        val clusterCoverage = activeClusterCells.toFloat() / totalCells
        val largestClusterRatio = largestClusterCells.toFloat() / totalCells

        val (semiMinRatio, nudeMinRatio) = when (sensitivity) {
            VisualSensitivity.LOW -> 0.18f to 0.36f
            VisualSensitivity.BALANCED -> 0.12f to 0.27f
            VisualSensitivity.STRICT -> 0.08f to 0.20f
        }

        val score = max(clusterCoverage, largestClusterRatio * 1.15f).coerceIn(0f, 1f)
        val level = when {
            clusters.isEmpty() -> VisualExposureLevel.NONE
            score >= nudeMinRatio -> VisualExposureLevel.NUDE
            score >= semiMinRatio -> VisualExposureLevel.SEMI_NUDE
            else -> VisualExposureLevel.NONE
        }

        return VisualDetectionResult(
            level = level,
            exposureScore = score,
            regions = if (level == VisualExposureLevel.NONE) emptyList() else clusters.take(4)
        )
    }

    private fun isSkinPixel(r: Int, g: Int, b: Int): Boolean {
        // Dual-space RGB + YCbCr human skin gamut filter
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        if (r <= 85 || g <= 35 || b <= 15) return false
        if ((maxC - minC) <= 12) return false
        if (abs(r - g) <= 10 || r <= g || r <= b) return false

        val y = (0.299f * r + 0.587f * g + 0.114f * b)
        val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
        val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b

        return y > 55f && cb in 76f..128f && cr in 132f..176f
    }
}
