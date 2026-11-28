package com.tripperbridge.nav

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ClassificationResult(
    val maneuver: ManeuverType,
    val confidence: Float,
    val dHashHex: String
)

object TurnIconClassifier {
    const val GRID_SIZE = 32

    private val templates: Map<ManeuverType, BooleanArray> by lazy { buildCanonicalTemplates() }
    private val templateDHashes: Map<ManeuverType, Long> by lazy {
        templates.mapValues { (_, mask) -> computeDHash(mask) }
    }

    fun classifyBitmap(bitmap: Bitmap, instructionHint: String = ""): ClassificationResult {
        val scaled = if (bitmap.width == GRID_SIZE && bitmap.height == GRID_SIZE) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, GRID_SIZE, GRID_SIZE, true)
        }
        val mask = extractForegroundMask(scaled)
        if (scaled !== bitmap) scaled.recycle()
        return classifyMask(mask, instructionHint)
    }

    fun classifyMask(mask: BooleanArray, instructionHint: String = ""): ClassificationResult {
        require(mask.size == GRID_SIZE * GRID_SIZE) { "Expected ${GRID_SIZE * GRID_SIZE} mask cells" }

        val hash = computeDHash(mask)
        val hashHex = "%016X".format(hash)
        val hintManeuver = parseInstructionHint(instructionHint)

        // Score against canonical 32x32 silhouettes using blurred Dice overlap + dHash similarity
        val blurredInput = dilate3x3(mask)
        var bestType = ManeuverType.UNKNOWN
        var bestScore = 0f

        for ((type, template) in templates) {
            val blurredTemplate = dilate3x3(template)
            val overlapScore = computeSoftDice(mask, blurredInput, template, blurredTemplate)
            val hamming = java.lang.Long.bitCount(hash xor (templateDHashes[type] ?: 0L))
            val hashScore = 1f - (hamming / 64f)
            val combined = (overlapScore * 0.72f) + (hashScore * 0.28f)
            if (combined > bestScore) {
                bestScore = combined
                bestType = type
            }
        }

        // Refine roundabout exit, flyover, or explicit text instructions when available
        val finalManeuver = when {
            hintManeuver == ManeuverType.FLYOVER && (
                bestScore < 0.72f ||
                    bestType == ManeuverType.STRAIGHT ||
                    bestType == ManeuverType.SLIGHT_LEFT ||
                    bestType == ManeuverType.SLIGHT_RIGHT ||
                    bestType == ManeuverType.FORK_LEFT ||
                    bestType == ManeuverType.FORK_RIGHT
                ) -> ManeuverType.FLYOVER
            hintManeuver != null && (
                bestScore < 0.58f ||
                    (hintManeuver.name.startsWith("ROUNDABOUT_EXIT") &&
                        (bestType == ManeuverType.ROUNDABOUT_GENERIC || bestType.name.startsWith("ROUNDABOUT")))
                ) -> hintManeuver
            bestScore >= 0.36f -> bestType
            hintManeuver != null -> hintManeuver
            else -> ManeuverType.UNKNOWN
        }

        val finalConfidence = if (hintManeuver == finalManeuver && hintManeuver != null) {
            max(bestScore, 0.85f)
        } else {
            bestScore.coerceIn(0f, 1f)
        }

        return ClassificationResult(
            maneuver = finalManeuver,
            confidence = finalConfidence,
            dHashHex = hashHex
        )
    }

    fun parseInstructionHint(instruction: String): ManeuverType? {
        if (instruction.isBlank()) return null
        val lower = instruction.lowercase()
        return when {
            "rerouting" in lower -> ManeuverType.REROUTING
            "destination" in lower || "arrive" in lower || "arrived" in lower -> ManeuverType.DESTINATION
            "u-turn" in lower || "u turn" in lower -> {
                if ("right" in lower) ManeuverType.U_TURN_RIGHT else ManeuverType.U_TURN_LEFT
            }
            "roundabout" in lower || "rotary" in lower || "traffic circle" in lower -> {
                when {
                    "1st" in lower || "first" in lower -> ManeuverType.ROUNDABOUT_EXIT_1
                    "2nd" in lower || "second" in lower -> ManeuverType.ROUNDABOUT_EXIT_2
                    "3rd" in lower || "third" in lower -> ManeuverType.ROUNDABOUT_EXIT_3
                    "4th" in lower || "fourth" in lower -> ManeuverType.ROUNDABOUT_EXIT_4
                    else -> ManeuverType.ROUNDABOUT_GENERIC
                }
            }
            "sharp left" in lower -> ManeuverType.SHARP_LEFT
            "sharp right" in lower -> ManeuverType.SHARP_RIGHT
            "flyover" in lower || "overpass" in lower || "elevated" in lower || "take the ramp" in lower || "take ramp" in lower -> ManeuverType.FLYOVER
            "slight left" in lower || "bear left" in lower -> ManeuverType.SLIGHT_LEFT
            "slight right" in lower || "bear right" in lower -> ManeuverType.SLIGHT_RIGHT
            "keep left" in lower || "fork left" in lower -> ManeuverType.FORK_LEFT
            "keep right" in lower || "fork right" in lower -> ManeuverType.FORK_RIGHT
            "merge" in lower -> ManeuverType.MERGE
            "turn left" in lower -> ManeuverType.LEFT
            "turn right" in lower -> ManeuverType.RIGHT
            "continue straight" in lower || "head " in lower || "go straight" in lower -> ManeuverType.STRAIGHT
            else -> null
        }
    }

    internal fun extractForegroundMask(bitmap: Bitmap): BooleanArray {
        val pixels = IntArray(GRID_SIZE * GRID_SIZE)
        bitmap.getPixels(pixels, 0, GRID_SIZE, 0, 0, GRID_SIZE, GRID_SIZE)

        // Check corner pixels to adapt automatically to transparent, dark, or light backgrounds
        val corners = listOf(
            pixels[0],
            pixels[GRID_SIZE - 1],
            pixels[(GRID_SIZE - 1) * GRID_SIZE],
            pixels[GRID_SIZE * GRID_SIZE - 1]
        )
        val hasTransparentBg = corners.count { Color.alpha(it) < 40 } >= 2
        val avgBgLum = corners.map { luminance(it) }.average().toFloat()

        val mask = BooleanArray(GRID_SIZE * GRID_SIZE)
        for (i in pixels.indices) {
            val px = pixels[i]
            val alpha = Color.alpha(px)
            mask[i] = if (hasTransparentBg) {
                alpha >= 96
            } else {
                alpha >= 96 && abs(luminance(px) - avgBgLum) > 42f
            }
        }
        return mask
    }

    private fun luminance(color: Int): Float =
        0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)

    internal fun computeDHash(mask: BooleanArray): Long {
        // Downsample 32x32 to 9x8 block densities for 64-bit horizontal difference hash
        var hash = 0L
        var bit = 0
        for (row in 0 until 8) {
            var prev = blockDensity(mask, row * 4, (row + 1) * 4, 0, 3)
            for (col in 1..8) {
                val x0 = (col * 32) / 9
                val x1 = ((col + 1) * 32) / 9
                val cur = blockDensity(mask, row * 4, (row + 1) * 4, x0, x1)
                if (cur >= prev && cur > 0f) {
                    hash = hash or (1L shl bit)
                }
                prev = cur
                bit++
            }
        }
        return hash
    }

    private fun blockDensity(mask: BooleanArray, y0: Int, y1: Int, x0: Int, x1: Int): Float {
        var hits = 0
        var total = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (mask[y * GRID_SIZE + x]) hits++
                total++
            }
        }
        return if (total == 0) 0f else hits.toFloat() / total
    }

    private fun dilate3x3(src: BooleanArray): BooleanArray {
        val out = BooleanArray(src.size)
        for (y in 0 until GRID_SIZE) {
            for (x in 0 until GRID_SIZE) {
                var any = false
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until GRID_SIZE) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx in 0 until GRID_SIZE && src[ny * GRID_SIZE + nx]) {
                            any = true
                            break
                        }
                    }
                    if (any) break
                }
                out[y * GRID_SIZE + x] = any
            }
        }
        return out
    }

    private fun computeSoftDice(
        a: BooleanArray,
        aDilated: BooleanArray,
        b: BooleanArray,
        bDilated: BooleanArray
    ): Float {
        var aHits = 0
        var bHits = 0
        var aTotal = 0
        var bTotal = 0
        for (i in a.indices) {
            if (a[i]) {
                aTotal++
                if (bDilated[i]) aHits++
            }
            if (b[i]) {
                bTotal++
                if (aDilated[i]) bHits++
            }
        }
        val denom = aTotal + bTotal
        return if (denom == 0) 0f else (aHits + bHits).toFloat() / denom
    }

    internal fun renderTemplateForTest(type: ManeuverType): BooleanArray =
        templates[type]?.copyOf() ?: BooleanArray(GRID_SIZE * GRID_SIZE)

    private fun buildCanonicalTemplates(): Map<ManeuverType, BooleanArray> = mapOf(
        ManeuverType.STRAIGHT to canvas {
            line(16, 28, 16, 5, 2.2f)
            line(16, 5, 10, 12, 2.0f)
            line(16, 5, 22, 12, 2.0f)
        },
        ManeuverType.LEFT to canvas {
            line(20, 28, 20, 12, 2.2f)
            line(20, 12, 6, 12, 2.2f)
            line(6, 12, 12, 7, 2.0f)
            line(6, 12, 12, 17, 2.0f)
        },
        ManeuverType.RIGHT to canvas {
            line(12, 28, 12, 12, 2.2f)
            line(12, 12, 26, 12, 2.2f)
            line(26, 12, 20, 7, 2.0f)
            line(26, 12, 20, 17, 2.0f)
        },
        ManeuverType.SLIGHT_LEFT to canvas {
            line(20, 28, 20, 17, 2.1f)
            line(20, 17, 9, 6, 2.1f)
            line(9, 6, 9, 13, 1.9f)
            line(9, 6, 16, 6, 1.9f)
        },
        ManeuverType.SLIGHT_RIGHT to canvas {
            line(12, 28, 12, 17, 2.1f)
            line(12, 17, 23, 6, 2.1f)
            line(23, 6, 23, 13, 1.9f)
            line(23, 6, 16, 6, 1.9f)
        },
        ManeuverType.SHARP_LEFT to canvas {
            line(21, 28, 21, 10, 2.1f)
            line(21, 10, 8, 21, 2.1f)
            line(8, 21, 8, 14, 1.9f)
            line(8, 21, 15, 21, 1.9f)
        },
        ManeuverType.SHARP_RIGHT to canvas {
            line(11, 28, 11, 10, 2.1f)
            line(11, 10, 24, 21, 2.1f)
            line(24, 21, 24, 14, 1.9f)
            line(24, 21, 17, 21, 1.9f)
        },
        ManeuverType.U_TURN_LEFT to canvas {
            line(22, 28, 22, 11, 2.0f)
            line(22, 11, 16, 6, 2.0f)
            line(16, 6, 10, 11, 2.0f)
            line(10, 11, 10, 24, 2.0f)
            line(10, 24, 6, 19, 1.8f)
            line(10, 24, 14, 19, 1.8f)
        },
        ManeuverType.U_TURN_RIGHT to canvas {
            line(10, 28, 10, 11, 2.0f)
            line(10, 11, 16, 6, 2.0f)
            line(16, 6, 22, 11, 2.0f)
            line(22, 11, 22, 24, 2.0f)
            line(22, 24, 18, 19, 1.8f)
            line(22, 24, 26, 19, 1.8f)
        },
        ManeuverType.ROUNDABOUT_GENERIC to canvas {
            circle(16, 16, 6f, 2.0f)
            line(16, 28, 16, 22, 2.0f)
            line(16, 10, 16, 4, 2.0f)
            line(16, 4, 12, 8, 1.8f)
            line(16, 4, 20, 8, 1.8f)
        },
        ManeuverType.FORK_LEFT to canvas {
            line(16, 28, 16, 17, 2.0f)
            line(16, 17, 22, 9, 1.7f)
            line(16, 17, 9, 8, 2.1f)
            line(9, 8, 9, 14, 1.9f)
            line(9, 8, 15, 8, 1.9f)
        },
        ManeuverType.FORK_RIGHT to canvas {
            line(16, 28, 16, 17, 2.0f)
            line(16, 17, 10, 9, 1.7f)
            line(16, 17, 23, 8, 2.1f)
            line(23, 8, 23, 14, 1.9f)
            line(23, 8, 17, 8, 1.9f)
        },
        ManeuverType.MERGE to canvas {
            line(10, 27, 16, 16, 2.0f)
            line(22, 27, 16, 16, 2.0f)
            line(16, 16, 16, 5, 2.2f)
            line(16, 5, 11, 10, 1.9f)
            line(16, 5, 21, 10, 1.9f)
        },
        ManeuverType.FLYOVER to canvas {
            line(5, 26, 26, 26, 1.8f)
            line(6, 22, 16, 12, 2.1f)
            line(16, 12, 25, 7, 2.1f)
            line(25, 7, 19, 6, 1.9f)
            line(25, 7, 23, 13, 1.9f)
        },
        ManeuverType.DESTINATION to canvas {
            line(9, 28, 9, 6, 2.0f)
            rect(9, 6, 24, 16)
        }
    )

    private class MaskCanvas {
        val mask = BooleanArray(GRID_SIZE * GRID_SIZE)

        fun line(x0: Int, y0: Int, x1: Int, y1: Int, radius: Float) {
            val dx = (x1 - x0).toFloat()
            val dy = (y1 - y0).toFloat()
            val steps = max(abs(dx), abs(dy)).toInt().coerceAtLeast(1) * 2
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                paintDisc(x0 + dx * t, y0 + dy * t, radius)
            }
        }

        fun circle(cx: Int, cy: Int, r: Float, stroke: Float) {
            for (y in 0 until GRID_SIZE) {
                for (x in 0 until GRID_SIZE) {
                    val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toFloat())
                    if (abs(d - r) <= stroke * 0.65f) {
                        mask[y * GRID_SIZE + x] = true
                    }
                }
            }
        }

        fun rect(x0: Int, y0: Int, x1: Int, y1: Int) {
            for (y in max(0, y0)..min(GRID_SIZE - 1, y1)) {
                for (x in max(0, x0)..min(GRID_SIZE - 1, x1)) {
                    mask[y * GRID_SIZE + x] = true
                }
            }
        }

        private fun paintDisc(cx: Float, cy: Float, r: Float) {
            val minX = max(0, (cx - r).toInt())
            val maxX = min(GRID_SIZE - 1, (cx + r).toInt() + 1)
            val minY = max(0, (cy - r).toInt())
            val maxY = min(GRID_SIZE - 1, (cy + r).toInt() + 1)
            for (y in minY..maxY) {
                for (x in minX..maxX) {
                    val dx = x - cx
                    val dy = y - cy
                    if (dx * dx + dy * dy <= r * r) {
                        mask[y * GRID_SIZE + x] = true
                    }
                }
            }
        }
    }

    private fun canvas(block: MaskCanvas.() -> Unit): BooleanArray =
        MaskCanvas().apply(block).mask
}
