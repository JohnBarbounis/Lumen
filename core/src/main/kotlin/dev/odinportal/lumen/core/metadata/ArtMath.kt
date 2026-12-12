package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.db.ArtUsageRow
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Stored derivative sizes (docs/DESIGN_SYSTEM.md §9). [fit] keeps the aspect ratio within the box instead of cropping. */
enum class Derivative(val width: Int, val height: Int, val fit: Boolean = false) {
    COVER(600, 900),
    SQUARE(512, 512),
    WIDE_GRID(920, 430),
    HERO(1920, 1080),
    HERO_BLUR(240, 135),
    LOGO(1280, 720, fit = true),
    SCREENSHOT_THUMB(480, 270),
    SCREENSHOT_FULL(1920, 1080),
    TRAILER_POSTER(480, 270),
}

/**
 * Layout of an app's tile in the Apps grid (a square, edge to edge in the app's own art). An adaptive icon's background
 * fills it the way a launcher shows it (its 72-unit viewport across the tile, the 18-unit bleed cut off), and its
 * foreground sits centred a little smaller than a launcher draws it, so the mark is large without crowding the edges or
 * the name shown on focus. A legacy icon is drawn at [LEGACY_FRACTION] on a fill from [ArtMath.appTileFill].
 */
object AppTile {
    /** Background layer side over the tile side: 108 / 72. */
    const val BACKGROUND_LAYER_SCALE = 1.5f
    /** Foreground layer side over the tile side (a typical 48-unit mark then spans about 58 % of the tile). */
    const val FOREGROUND_LAYER_SCALE = 1.3f
    const val LEGACY_FRACTION = 0.6f
    const val OPAQUE_ALPHA = 200
    const val FULL_SQUARE_EDGE_SHARE = 0.75f
    const val DARK_ICON_LUMA = 40
    const val FILL_DARKEN = 0.35f
    const val DEFAULT_FILL = 0xFF2A2D33.toInt()
    const val LIGHT_FILL = 0xFFE4E6EA.toInt()

    /** A square of [fraction] × [size], centred on the tile (it can reach past the tile's edges). */
    fun centred(size: Int, fraction: Float): CropRect {
        val side = kotlin.math.round(size * fraction).toInt()
        val offset = (size - side) / 2
        return CropRect(offset, offset, side, side)
    }

    fun backgroundRect(size: Int): CropRect = centred(size, BACKGROUND_LAYER_SCALE)
    fun foregroundRect(size: Int): CropRect = centred(size, FOREGROUND_LAYER_SCALE)
    fun legacyRect(size: Int): CropRect = centred(size, LEGACY_FRACTION)
}

data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

data class Size(val width: Int, val height: Int)

/** Pure pixel and size arithmetic of the ingest pipeline, kept free of Android types so it is unit-testable. */
object ArtMath {
    const val STORAGE_CAP_BYTES = 1_500L * 1024 * 1024
    const val MAX_SOURCE_DIMENSION = 8192

    /** The largest power of two that still decodes at least [reqWidth] x [reqHeight] (or the whole image if smaller). */
    fun inSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        require(srcWidth > 0 && srcHeight > 0 && reqWidth > 0 && reqHeight > 0)
        var sample = 1
        while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) sample *= 2
        return sample
    }

    /** Decode target for a derivative: a crop needs both sides covered, a fit only needs to reach the box. */
    fun decodeTarget(srcWidth: Int, srcHeight: Int, derivative: Derivative): Size {
        if (!derivative.fit) return Size(derivative.width, derivative.height)
        val fitted = fitWithin(srcWidth, srcHeight, derivative.width, derivative.height)
        return Size(fitted.width, fitted.height)
    }

    /** The centred window of the source with the target's aspect ratio. */
    fun centerCrop(srcWidth: Int, srcHeight: Int, targetWidth: Int, targetHeight: Int): CropRect {
        val srcAspect = srcWidth.toDouble() / srcHeight
        val targetAspect = targetWidth.toDouble() / targetHeight
        return if (srcAspect > targetAspect) {
            val width = (srcHeight * targetAspect).roundToInt().coerceIn(1, srcWidth)
            CropRect((srcWidth - width) / 2, 0, width, srcHeight)
        } else {
            val height = (srcWidth / targetAspect).roundToInt().coerceIn(1, srcHeight)
            CropRect(0, (srcHeight - height) / 2, srcWidth, height)
        }
    }

    /**
     * Whether a logo is see-through: at least [MIN_CLEAR_SHARE] of its pixels ([alphas], 0 to 255) are clear. A logo is
     * drawn straight over the art; one with an opaque or plated background (a JPEG saved as PNG, a logo on a grey plate)
     * would show as a box there, so it is skipped for the next candidate (or the game's name).
     */
    fun isSeeThrough(alphas: IntArray): Boolean {
        if (alphas.isEmpty()) return false
        val clear = alphas.count { it <= CLEAR_ALPHA }
        return clear >= alphas.size * MIN_CLEAR_SHARE
    }

    private const val CLEAR_ALPHA = 16
    private const val MIN_CLEAR_SHARE = 0.05

    /** Scales down to fit inside the box keeping the aspect ratio; never scales up. */
    fun fitWithin(srcWidth: Int, srcHeight: Int, maxWidth: Int, maxHeight: Int): Size {
        val scale = minOf(1.0, maxWidth.toDouble() / srcWidth, maxHeight.toDouble() / srcHeight)
        return Size((srcWidth * scale).roundToInt().coerceAtLeast(1), (srcHeight * scale).roundToInt().coerceAtLeast(1))
    }

    /**
     * The square window of a non-square picture with the most detail (after Selene's `CoverCrop`): detail per line
     * along the long side from neighbour differences, leaning to the top of a tall picture and the middle of a wide one.
     * [luma] is a small greyscale copy, row-major.
     */
    fun smartSquare(luma: IntArray, width: Int, height: Int): CropRect {
        require(luma.size == width * height)
        val ratio = width.toDouble() / height
        if (ratio > 0.92 && ratio < 1.08) {
            val side = minOf(width, height)
            return CropRect((width - side) / 2, (height - side) / 2, side, side)
        }
        val tall = height > width
        val length = if (tall) height else width
        val window = if (tall) width else height
        val detail = DoubleArray(length)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val value = luma[y * width + x]
                var diff = 0
                if (x + 1 < width) diff += abs(value - luma[y * width + x + 1])
                if (y + 1 < height) diff += abs(value - luma[(y + 1) * width + x])
                detail[if (tall) y else x] += diff.toDouble()
            }
        }
        val prefix = DoubleArray(length + 1)
        for (i in 0 until length) prefix[i + 1] = prefix[i] + detail[i]
        val starts = length - window
        var bestStart = 0
        var bestScore = Double.NEGATIVE_INFINITY
        for (start in 0..starts) {
            val at = if (starts == 0) 0.0 else start.toDouble() / starts
            val bias = if (tall) 1 - 0.20 * at else 1 - 0.30 * abs(at - 0.5) * 2
            val score = (prefix[start + window] - prefix[start]) * bias
            if (score > bestScore) {
                bestScore = score
                bestStart = start
            }
        }
        return if (tall) CropRect(0, bestStart, width, window) else CropRect(bestStart, 0, window, height)
    }

    /** Scales a crop found on a small copy back to the full-size source. */
    fun scaleCrop(rect: CropRect, fromWidth: Int, fromHeight: Int, toWidth: Int, toHeight: Int): CropRect {
        val sx = toWidth.toDouble() / fromWidth
        val sy = toHeight.toDouble() / fromHeight
        val left = (rect.left * sx).roundToInt().coerceIn(0, toWidth - 1)
        val top = (rect.top * sy).roundToInt().coerceIn(0, toHeight - 1)
        val width = (rect.width * sx).roundToInt().coerceIn(1, toWidth - left)
        val height = (rect.height * sy).roundToInt().coerceIn(1, toHeight - top)
        val side = minOf(width, height)
        return CropRect(left, top, side, side)
    }

    /** In-place box blur of ARGB pixels; three passes approximate a Gaussian. Alpha is kept. */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
        if (radius < 1) return
        val scratch = IntArray(pixels.size)
        repeat(passes) {
            blurLine(pixels, scratch, width, height, radius, horizontal = true)
            blurLine(scratch, pixels, width, height, radius, horizontal = false)
        }
    }

    private fun blurLine(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val window = radius * 2 + 1
        for (line in 0 until lines) {
            fun index(i: Int): Int {
                val clamped = i.coerceIn(0, length - 1)
                return if (horizontal) line * width + clamped else clamped * width + line
            }
            var a = 0; var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) {
                val c = src[index(i)]
                a += c ushr 24; r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
            }
            for (i in 0 until length) {
                dst[index(i)] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = src[index(i - radius)]
                val inc = src[index(i + radius + 1)]
                a += (inc ushr 24) - (out ushr 24)
                r += ((inc shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inc shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inc and 0xFF) - (out and 0xFF)
            }
        }
    }

    /**
     * The most common colourful tone of a small copy (4 bits per channel buckets, weighted towards saturation); falls
     * back to the average colour when the picture is grey. Transparent, near-black and near-white pixels are skipped.
     */
    fun dominantColor(pixels: IntArray): Int? {
        val weights = DoubleArray(4096)
        val sums = Array(4096) { LongArray(3) }
        val counts = LongArray(4096)
        var total = 0L
        var avgR = 0L; var avgG = 0L; var avgB = 0L
        for (c in pixels) {
            if ((c ushr 24) < 128) continue
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            avgR += r; avgG += g; avgB += b; total++
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            if (max < 24 || min > 232) continue
            val saturation = if (max == 0) 0.0 else (max - min).toDouble() / max
            val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            weights[bucket] += 0.25 + saturation
            sums[bucket][0] += r.toLong(); sums[bucket][1] += g.toLong(); sums[bucket][2] += b.toLong()
            counts[bucket]++
        }
        if (total == 0L) return null
        var best = -1
        for (i in weights.indices) if (weights[i] > 0 && (best < 0 || weights[i] > weights[best])) best = i
        if (best < 0) return argb((avgR / total).toInt(), (avgG / total).toInt(), (avgB / total).toInt())
        val count = counts[best]
        return argb((sums[best][0] / count).toInt(), (sums[best][1] / count).toInt(), (sums[best][2] / count).toInt())
    }

    /**
     * The fill behind a legacy (non-adaptive) app icon on its Apps tile, from a small render of the icon: its own edge
     * colour when the icon is a full square (the tile then reads as the icon grown), else its dominant colour, darkened
     * so the icon stays visible on it; a mostly black icon gets a light tile instead. [AppTile.DEFAULT_FILL] when the
     * render is empty.
     */
    fun appTileFill(pixels: IntArray, width: Int, height: Int): Int {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return AppTile.DEFAULT_FILL
        var edges = 0
        var opaque = 0
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (y != 0 && y != height - 1 && x != 0 && x != width - 1) continue
                edges++
                val c = pixels[y * width + x]
                if ((c ushr 24) < AppTile.OPAQUE_ALPHA) continue
                opaque++
                r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
            }
        }
        if (opaque > 0 && opaque >= edges * AppTile.FULL_SQUARE_EDGE_SHARE) {
            return argb((r / opaque).toInt(), (g / opaque).toInt(), (b / opaque).toInt())
        }
        val dominant = dominantColor(pixels) ?: return AppTile.DEFAULT_FILL
        val luma = (((dominant shr 16) and 0xFF) * 299 + ((dominant shr 8) and 0xFF) * 587 + (dominant and 0xFF) * 114) / 1000
        return if (luma < AppTile.DARK_ICON_LUMA) AppTile.LIGHT_FILL else darken(dominant, AppTile.FILL_DARKEN)
    }

    /** Mean relative luminance (Rec. 709, linearised sRGB) in 0..1, the input for adaptive scrims. */
    fun brightness(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 0f
        var sum = 0.0
        for (c in pixels) {
            val r = linear((c shr 16) and 0xFF); val g = linear((c shr 8) and 0xFF); val b = linear(c and 0xFF)
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        return sqrt(sum / pixels.size).toFloat().coerceIn(0f, 1f)
    }

    private fun linear(channel: Int): Double {
        val v = channel / 255.0
        return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    /** Blends [color] towards black by [amount] (0 keeps it, 1 is black). */
    fun darken(color: Int, amount: Float): Int {
        val keep = 1f - amount.coerceIn(0f, 1f)
        return argb(
            (((color shr 16) and 0xFF) * keep).roundToInt(),
            (((color shr 8) and 0xFF) * keep).roundToInt(),
            ((color and 0xFF) * keep).roundToInt(),
        )
    }

    fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /**
     * Games whose art goes first when the cache is over [capBytes]: never played before played, then the least recently
     * played; ties by the oldest fetch. Stops once enough is freed for [incomingBytes]; [keep] is never evicted.
     */
    fun evictionOrder(rows: List<ArtUsageRow>, capBytes: Long, incomingBytes: Long, keep: Set<String>): List<String> {
        val total = rows.sumOf { it.artBytes }
        var excess = total + incomingBytes - capBytes
        if (excess <= 0) return emptyList()
        val ordered = rows
            .filter { it.gameId !in keep && it.artBytes > 0 }
            .sortedWith(compareBy<ArtUsageRow>({ it.lastPlayedAt != null }, { it.lastPlayedAt ?: 0L }, { it.fetchedAtMillis }))
        val victims = mutableListOf<String>()
        for (row in ordered) {
            if (excess <= 0) break
            victims += row.gameId
            excess -= row.artBytes
        }
        return victims
    }
}
