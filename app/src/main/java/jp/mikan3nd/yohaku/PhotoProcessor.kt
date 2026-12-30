package jp.mikan3nd.yohaku

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

object PhotoProcessor {
    private const val MAX_PIXELS = 8_000_000L
    private const val MAX_BLUR_RECTS = 32
    private const val FALLBACK_BLUR_RADIUS = 8

    fun render(
        source: Bitmap,
        recipe: PhotoRecipe,
        lut: CubeLut? = null,
        blurRects: List<RectF> = emptyList(),
        metadataLines: List<String> = emptyList()
    ): Bitmap {
        require(!source.isRecycled && source.width > 0 && source.height > 0) { "Source bitmap is unavailable" }

        var output = copyToBudget(source)
        if (lut != null) {
            val graded = lut.applyTo(output)
            require(!graded.isRecycled && graded.width > 0 && graded.height > 0) { "LUT returned an invalid bitmap" }
            if (graded !== output) {
                val prior = output
                val finalBitmap = if (graded.width.toLong() * graded.height > MAX_PIXELS) {
                    copyToBudget(graded)
                } else {
                    graded.copy(Bitmap.Config.ARGB_8888, true)
                        ?: copyToBudget(graded)
                }
                if (!prior.isRecycled) prior.recycle()
                if (graded !== finalBitmap && !graded.isRecycled) graded.recycle()
                output = finalBitmap
            }
        }

        applyTone(output, recipe.exposureStops, recipe.grainAmount, recipe.vignetteAmount)
        if (recipe.halationAmount.isFinite() && recipe.halationAmount > 0f) {
            applyHighlightGlow(output, recipe.halationAmount.coerceIn(0f, 1f))
        }
        applyBlurRects(output, blurRects)
        drawWatermark(output, recipe.watermark, metadataLines)
        return output
    }

    private fun copyToBudget(source: Bitmap): Bitmap {
        val scale = min(1.0, sqrt(MAX_PIXELS.toDouble() / (source.width.toDouble() * source.height)))
        val width = max(1, (source.width * scale).toInt())
        val height = max(1, (source.height * scale).toInt())
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(source, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        return result
    }

    private fun applyTone(bitmap: Bitmap, exposureStops: Float, grainAmount: Float, vignetteAmount: Float) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val exposure = 2.0.pow((if (exposureStops.isFinite()) exposureStops else 0f).coerceIn(-5f, 5f).toDouble())
        val grain = (if (grainAmount.isFinite()) grainAmount else 0f).coerceIn(0f, 1f) * 64.0
        val vignette = (if (vignetteAmount.isFinite()) vignetteAmount else 0f).coerceIn(0f, 1f)
        val cx = (width - 1) * 0.5
        val cy = (height - 1) * 0.5
        val invX = if (cx > 0.0) 1.0 / cx else 0.0
        val invY = if (cy > 0.0) 1.0 / cy else 0.0

        for (y in 0 until height) {
            val ny = (y - cy) * invY
            for (x in 0 until width) {
                val index = y * width + x
                val color = pixels[index]
                val noise = if (grain > 0.0) (hashNoise(x, y) - 0.5) * grain else 0.0
                val nx = (x - cx) * invX
                val radial = max(0.0, nx * nx + ny * ny - 0.12)
                val shade = (1.0 - vignette * 0.46 * radial).coerceIn(0.12, 1.0)
                val red = (((color ushr 16) and 0xff) * exposure * shade + noise).toInt().coerceIn(0, 255)
                val green = (((color ushr 8) and 0xff) * exposure * shade + noise).toInt().coerceIn(0, 255)
                val blue = ((color and 0xff) * exposure * shade + noise).toInt().coerceIn(0, 255)
                pixels[index] = (color and -0x1000000) or (red shl 16) or (green shl 8) or blue
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun hashNoise(x: Int, y: Int): Double {
        var value = x * 0x1f123bb5 + y * 0x5f356495 + 0x6d2b79f5
        value = (value xor (value ushr 16)) * 0x7feb352d
        value = (value xor (value ushr 15)) * 0x846ca68b.toInt()
        value = value xor (value ushr 16)
        return (value.toLong() and 0xffffffffL).toDouble() / 4294967296.0
    }

    private fun applyHighlightGlow(bitmap: Bitmap, amount: Float) {
        val width = bitmap.width
        val height = bitmap.height
        val stride = max(1, ceil(sqrt(width.toDouble() * height / 1400.0)).toInt())
        val radius = (min(width, height) * 0.018f).coerceIn(2f, 36f)
        val blurRadius = (radius * 0.75f).coerceAtLeast(1f)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((amount * 50f).toInt().coerceIn(0, 50), 255, 226, 190)
            maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        val canvas = Canvas(bitmap)
        var drawn = 0
        var y = stride / 2
        while (y < height && drawn < 160) {
            var x = stride / 2
            while (x < width && drawn < 160) {
                val color = bitmap.getPixel(x, y)
                val luminance = (((color ushr 16) and 0xff) * 0.2126 + ((color ushr 8) and 0xff) * 0.7152 + (color and 0xff) * 0.0722)
                if (luminance >= 218.0 && (color ushr 24) != 0) {
                    canvas.drawCircle(x.toFloat(), y.toFloat(), radius, glowPaint)
                    drawn++
                }
                x += stride
            }
            y += stride
        }
        glowPaint.xfermode = null
        glowPaint.maskFilter = null
    }

    private fun applyBlurRects(bitmap: Bitmap, rects: List<RectF>) {
        val count = min(rects.size, MAX_BLUR_RECTS)
        for (index in 0 until count) {
            val rect = rects[index]
            if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.right.isFinite() || !rect.bottom.isFinite()) continue
            val left = rect.left.coerceIn(0f, bitmap.width.toFloat()).toInt()
            val top = rect.top.coerceIn(0f, bitmap.height.toFloat()).toInt()
            val right = rect.right.coerceIn(0f, bitmap.width.toFloat()).toInt()
            val bottom = rect.bottom.coerceIn(0f, bitmap.height.toFloat()).toInt()
            if (right <= left || bottom <= top) continue

            val clip = Rect(left, top, right, bottom)
            manualBlurInRect(bitmap, clip)
        }
    }

    private fun manualBlurInRect(bitmap: Bitmap, rect: Rect) {
        val width = rect.width()
        val height = rect.height()
        val count = width * height
        val source = IntArray(count)
        val horizontal = IntArray(count)
        val result = IntArray(count)
        bitmap.getPixels(source, 0, width, rect.left, rect.top, width, height)
        val radius = min(FALLBACK_BLUR_RADIUS, max(1, min(width, height) / 8))

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var a = 0; var r = 0; var g = 0; var b = 0; var samples = 0
                for (sx in max(0, x - radius)..min(width - 1, x + radius)) {
                    val c = source[row + sx]
                    a += c ushr 24; r += (c ushr 16) and 0xff; g += (c ushr 8) and 0xff; b += c and 0xff
                    samples++
                }
                horizontal[row + x] = ((a / samples) shl 24) or ((r / samples) shl 16) or ((g / samples) shl 8) or (b / samples)
            }
        }
        for (y in 0 until height) {
            for (x in 0 until width) {
                var a = 0; var r = 0; var g = 0; var b = 0; var samples = 0
                for (sy in max(0, y - radius)..min(height - 1, y + radius)) {
                    val c = horizontal[sy * width + x]
                    a += c ushr 24; r += (c ushr 16) and 0xff; g += (c ushr 8) and 0xff; b += c and 0xff
                    samples++
                }
                val originalAlpha = source[y * width + x] and -0x1000000
                result[y * width + x] = originalAlpha or ((r / samples) shl 16) or ((g / samples) shl 8) or (b / samples)
            }
        }
        bitmap.setPixels(result, 0, width, rect.left, rect.top, width, height)
    }

    private fun drawWatermark(bitmap: Bitmap, style: WatermarkStyle, metadata: List<String>) {
        if (style == WatermarkStyle.NONE) return
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val margin = (min(width, height) * 0.045f).coerceAtLeast(8f)
        val textSize = (min(width, height) * 0.026f).coerceIn(11f, 30f)
        val lines = metadata.asSequence().take(3).map { it.take(64) }.toList().ifEmpty { listOf("YOHAKU") }
        val canvas = Canvas(bitmap)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
        }
        val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            this.textSize = textSize * 0.72f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
        }
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            strokeWidth = (textSize * 0.07f).coerceAtLeast(1f)
        }
        val label = "YOHAKU"

        when (style) {
            WatermarkStyle.NONE -> Unit
            WatermarkStyle.CLASSIC -> {
                val x = margin
                val y = height - margin - textSize * (lines.size + 1)
                canvas.drawText(label, x, y, text)
                canvas.drawLine(x, y + textSize * 0.28f, x + text.measureText(label), y + textSize * 0.28f, rule)
                lines.forEachIndexed { i, line -> canvas.drawText(line, x, y + textSize * (1.05f + i * 0.78f), detail) }
            }
            WatermarkStyle.TECH -> {
                val x = margin
                val y = height - margin - textSize * (lines.size + 1)
                val bracket = textSize * 0.38f
                canvas.drawLine(x, y - textSize * 0.35f, x + bracket, y - textSize * 0.35f, rule)
                canvas.drawLine(x, y - textSize * 0.35f, x, y + textSize * (0.15f + lines.size * 0.78f), rule)
                canvas.drawText(label, x + bracket * 1.4f, y, text)
                lines.forEachIndexed { i, line -> canvas.drawText(line, x + bracket * 1.4f, y + textSize * (0.9f + i * 0.78f), detail) }
            }
            WatermarkStyle.MINIMAL -> {
                val line = lines.first()
                val x = max(margin, width - margin - detail.measureText(line))
                val y = height - margin
                canvas.drawText(line, x, y, detail)
                canvas.drawLine(x, y + textSize * 0.22f, x + detail.measureText(line), y + textSize * 0.22f, rule)
            }
        }
    }
}
