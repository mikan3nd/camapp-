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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PhotoProcessor {
    private const val MAX_PIXELS = 8_000_000L
    private const val MAX_BLUR_RECTS = 32
    private const val FALLBACK_BLUR_RADIUS = 8

    fun render(
        source: Bitmap,
        recipe: PhotoRecipe,
        lut: CubeLut? = null,
        blurRects: List<RectF> = emptyList(),
        metadataLines: List<String> = emptyList(),
        capturedAt: String? = null,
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
                    graded
                }
                if (!prior.isRecycled) prior.recycle()
                if (graded !== finalBitmap && !graded.isRecycled) graded.recycle()
                output = finalBitmap
            }
        }

        applyTone(output, recipe.exposureStops, recipe.grainAmount, recipe.vignetteAmount, recipe.lookPreset)
        when (recipe.lookPreset) {
            PhotoLookPreset.CCD_Y2K -> reduceDetailForRetroLook(output)
            PhotoLookPreset.DREAMY -> applyDreamySoftFocus(output)
            PhotoLookPreset.VHS -> applyVhsTreatment(output)
            else -> Unit
        }
        if (recipe.halationAmount.isFinite() && recipe.halationAmount > 0f) {
            applyHighlightGlow(output, recipe.halationAmount.coerceIn(0f, 1f))
        }
        if (recipe.dateStampEnabled) drawDateStamp(output, capturedAt)
        applyBlurRects(output, blurRects)
        if (recipe.frameEnabled) drawFrame(output, recipe.watermarkColor)
        drawWatermark(output, recipe, metadataLines)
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

    private fun applyTone(
        bitmap: Bitmap,
        exposureStops: Float,
        grainAmount: Float,
        vignetteAmount: Float,
        lookPreset: PhotoLookPreset,
    ) {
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
                var red = gradeChannel(((color ushr 16) and 0xff) * exposure * shade + noise, 0, lookPreset)
                var green = gradeChannel(((color ushr 8) and 0xff) * exposure * shade + noise, 1, lookPreset)
                var blue = gradeChannel((color and 0xff) * exposure * shade + noise, 2, lookPreset)
                val luminance = (red * 0.2126 + green * 0.7152 + blue * 0.0722) / 255.0
                when (lookPreset) {
                    PhotoLookPreset.SOFT_KOREAN -> {
                        val gray = red * 0.2126 + green * 0.7152 + blue * 0.0722
                        red = (gray + (red - gray) * 0.62 + 10.0).toInt().coerceIn(0, 255)
                        green = (gray + (green - gray) * 0.62 + 8.0).toInt().coerceIn(0, 255)
                        blue = (gray + (blue - gray) * 0.62 + 3.0).toInt().coerceIn(0, 255)
                    }
                    PhotoLookPreset.CINEMATIC -> {
                        val shadows = ((1.0 - luminance) * (1.0 - luminance)).coerceIn(0.0, 1.0)
                        val highlights = (luminance * luminance).coerceIn(0.0, 1.0)
                        red = (red + highlights * 18.0 - shadows * 4.0).toInt().coerceIn(0, 255)
                        green = (green + highlights * 5.0 + shadows * 5.0).toInt().coerceIn(0, 255)
                        blue = (blue - highlights * 5.0 + shadows * 17.0).toInt().coerceIn(0, 255)
                    }
                    else -> Unit
                }
                pixels[index] = (color and -0x1000000) or (red shl 16) or (green shl 8) or blue
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun gradeChannel(raw: Double, channel: Int, look: PhotoLookPreset): Int {
        val input = (raw / 255.0).coerceAtLeast(0.0)
        val value = when (look) {
            PhotoLookPreset.NATURAL -> input
            PhotoLookPreset.FILM_35MM -> {
                val contrast = (input - 0.38) * 1.18 + 0.38
                val rolled = if (contrast > 0.58) 0.58 + (contrast - 0.58) * 0.52 else contrast
                val shadowLift = 0.065 * (1.0 - input.coerceIn(0.0, 1.0)).pow(3.0)
                rolled + shadowLift + when (channel) { 0 -> 0.035; 2 -> -0.032; else -> 0.006 }
            }
            PhotoLookPreset.CCD_Y2K -> {
                val contrast = (input - 0.42) * 1.17 + 0.42
                val clipped = contrast + 0.13 * contrast * contrast
                clipped - 0.028 * (1.0 - input).coerceAtLeast(0.0) + when (channel) {
                    0 -> -0.028
                    2 -> 0.068
                    else -> 0.0
                }
            }
            PhotoLookPreset.RANGEFINDER -> {
                val contrast = (input - 0.46) * 1.34 + 0.46
                val rolled = if (contrast > 0.68) 0.68 + (contrast - 0.68) * 0.58 else contrast
                val toe = if (input < 0.24) 0.028 * (1.0 - input / 0.24) else 0.0
                rolled + toe + when (channel) { 0 -> 0.028; 2 -> -0.026; else -> 0.0 }
            }
            PhotoLookPreset.SOFT_KOREAN -> 0.52 + (input - 0.5) * 0.72 + when (channel) {
                0 -> 0.018
                2 -> -0.012
                else -> 0.006
            }
            PhotoLookPreset.CINEMATIC -> input
            PhotoLookPreset.DREAMY -> 0.5 + (input - 0.5) * 0.86 + when (channel) {
                0 -> 0.018
                2 -> 0.024
                else -> 0.004
            }
            PhotoLookPreset.VHS -> (input - 0.46) * 1.12 + 0.46
        }
        return (value * 255.0).toInt().coerceIn(0, 255)
    }

    private fun reduceDetailForRetroLook(bitmap: Bitmap) {
        val width = max(1, (bitmap.width * 0.74f).toInt())
        val height = max(1, (bitmap.height * 0.74f).toInt())
        val reduced = Bitmap.createScaledBitmap(bitmap, width, height, true)
        Canvas(bitmap).drawBitmap(reduced, null, Rect(0, 0, bitmap.width, bitmap.height), Paint(Paint.FILTER_BITMAP_FLAG))
        if (reduced !== bitmap && !reduced.isRecycled) reduced.recycle()
    }

    private fun applyDreamySoftFocus(bitmap: Bitmap) {
        val width = max(1, bitmap.width / 16)
        val height = max(1, bitmap.height / 16)
        val softLayer = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 102
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
        Canvas(bitmap).drawBitmap(softLayer, null, Rect(0, 0, bitmap.width, bitmap.height), paint)
        paint.xfermode = null
        if (softLayer !== bitmap && !softLayer.isRecycled) softLayer.recycle()
        Canvas(bitmap).drawColor(Color.argb(12, 255, 178, 214), PorterDuff.Mode.SRC_OVER)
    }

    private fun applyVhsTreatment(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 1 || height <= 0) return
        val shift = (width / 720).coerceIn(1, 4)
        val source = IntArray(width)
        val output = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(source, 0, width, 0, y, width, 1)
            val scanline = if (y % 3 == 1) 0.84 else 1.0
            for (x in 0 until width) {
                val base = source[x]
                val redSource = source[(x - shift).coerceAtLeast(0)]
                val blueSource = source[(x + shift).coerceAtMost(width - 1)]
                val red = (((redSource ushr 16) and 0xff) * scanline).toInt().coerceIn(0, 255)
                val green = (((base ushr 8) and 0xff) * scanline).toInt().coerceIn(0, 255)
                val blue = ((blueSource and 0xff) * scanline).toInt().coerceIn(0, 255)
                output[x] = (base and -0x1000000) or (red shl 16) or (green shl 8) or blue
            }
            bitmap.setPixels(output, 0, width, 0, y, width, 1)
        }
    }

    private fun drawDateStamp(bitmap: Bitmap, capturedAt: String?) {
        val date = capturedAt?.let(::parseExifDate)
            ?: SimpleDateFormat("yy MM dd", Locale.US).format(Date())
        val size = (min(bitmap.width, bitmap.height) * 0.041f).coerceIn(16f, 42f)
        val margin = (size * 0.72f).coerceAtLeast(8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 154, 77)
            textSize = size
            typeface = android.graphics.Typeface.create("sans-serif-mono", android.graphics.Typeface.BOLD)
            setShadowLayer(2.5f, 1f, 1f, Color.BLACK)
        }
        val canvas = Canvas(bitmap)
        canvas.drawText(date, bitmap.width - margin - paint.measureText(date), bitmap.height - margin, paint)
    }

    private fun parseExifDate(value: String): String? = runCatching {
        val parts = value.trim().take(10).split(':')
        require(parts.size == 3 && parts[0].length == 4 && parts[1].length == 2 && parts[2].length == 2)
        "${parts[0].takeLast(2)} ${parts[1]} ${parts[2]}"
    }.getOrNull()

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
                val index = y * width + x
                val originalAlpha = source[index] and -0x1000000
                source[index] = originalAlpha or ((r / samples) shl 16) or ((g / samples) shl 8) or (b / samples)
            }
        }
        bitmap.setPixels(source, 0, width, rect.left, rect.top, width, height)
    }

    private fun drawFrame(bitmap: Bitmap, color: Int) {
        val shortSide = min(bitmap.width, bitmap.height).toFloat()
        val inset = (shortSide * 0.025f).coerceAtLeast(8f)
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = (shortSide * 0.003f).coerceIn(1.5f, 5f)
        }
        val canvas = Canvas(bitmap)
        canvas.drawRect(inset, inset, bitmap.width - inset, bitmap.height - inset, framePaint)
        framePaint.strokeWidth = (framePaint.strokeWidth * 0.38f).coerceAtLeast(1f)
        canvas.drawRect(inset * 1.45f, inset * 1.45f, bitmap.width - inset * 1.45f, bitmap.height - inset * 1.45f, framePaint)
    }

    private fun drawWatermark(bitmap: Bitmap, recipe: PhotoRecipe, metadata: List<String>) {
        val style = recipe.watermark
        if (style == WatermarkStyle.NONE && recipe.photographerName.isBlank()) return
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val margin = (min(width, height) * 0.045f).coerceAtLeast(8f)
        val textSize = (min(width, height) * 0.026f * recipe.watermarkScale).coerceIn(9f, 48f)
        val label = recipe.watermarkText.trim().ifBlank { "YOHAKU" }.take(64)
        val allLines = buildList {
            addAll(metadata)
            recipe.photographerName.trim().takeIf(String::isNotEmpty)?.let { add(it) }
        }.asSequence().map { it.take(64) }.take(5).toList()
        val lines = allLines
        val canvas = Canvas(bitmap)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = recipe.watermarkColor
            this.textSize = textSize
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
        }
        val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (recipe.watermarkColor and 0x00ffffff) or (0xdc shl 24)
            this.textSize = textSize * 0.72f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
        }
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = recipe.watermarkColor
            strokeWidth = (textSize * 0.07f).coerceAtLeast(1f)
        }
        val isRight = recipe.watermarkPosition == WatermarkPosition.BOTTOM_RIGHT || recipe.watermarkPosition == WatermarkPosition.TOP_RIGHT
        val isTop = recipe.watermarkPosition == WatermarkPosition.TOP_LEFT || recipe.watermarkPosition == WatermarkPosition.TOP_RIGHT
        val anchorX = if (isRight) width - margin else margin
        val baseline = if (isTop) margin + textSize else height - margin - textSize * (lines.size * 0.78f)
        fun drawAligned(value: String, x: Float, y: Float, paint: Paint, right: Boolean = isRight) {
            canvas.drawText(value, if (right) x - paint.measureText(value) else x, y, paint)
        }

        when (style) {
            WatermarkStyle.NONE -> lines.forEachIndexed { i, line ->
                drawAligned(line, anchorX, baseline + i * textSize * 0.78f, detail)
            }
            WatermarkStyle.CLASSIC -> {
                val y = if (isTop) margin + textSize else baseline - textSize * 0.9f
                drawAligned(label, anchorX, y, text)
                val labelX = if (isRight) anchorX - text.measureText(label) else anchorX
                canvas.drawLine(labelX, y + textSize * 0.28f, labelX + text.measureText(label), y + textSize * 0.28f, rule)
                lines.forEachIndexed { i, line -> drawAligned(line, anchorX, y + textSize * (1.05f + i * 0.78f), detail) }
            }
            WatermarkStyle.TECH -> {
                val bracket = textSize * 0.38f
                val y = if (isTop) margin + textSize else baseline - textSize * 0.9f
                val blockX = if (isRight) anchorX - max(text.measureText(label), lines.maxOfOrNull(detail::measureText) ?: 0f) - bracket * 1.5f else anchorX
                val edgeX = if (isRight) blockX + max(text.measureText(label), lines.maxOfOrNull(detail::measureText) ?: 0f) + bracket * 1.35f else blockX
                canvas.drawLine(if (isRight) edgeX else blockX, y - textSize * 0.35f, if (isRight) edgeX - bracket else blockX + bracket, y - textSize * 0.35f, rule)
                canvas.drawLine(if (isRight) edgeX else blockX, y - textSize * 0.35f, if (isRight) edgeX else blockX, y + textSize * (0.15f + lines.size * 0.78f), rule)
                drawAligned(label, if (isRight) edgeX - bracket * 1.4f else blockX + bracket * 1.4f, y, text, right = isRight)
                lines.forEachIndexed { i, line -> drawAligned(line, if (isRight) edgeX - bracket * 1.4f else blockX + bracket * 1.4f, y + textSize * (0.9f + i * 0.78f), detail, right = isRight) }
            }
            WatermarkStyle.MINIMAL -> {
                val line = lines.firstOrNull() ?: label
                drawAligned(line, anchorX, if (isTop) baseline + textSize else height - margin, detail)
                val lineWidth = detail.measureText(line)
                val x = if (isRight) anchorX - lineWidth else anchorX
                val y = if (isTop) baseline + textSize else height - margin
                canvas.drawLine(x, y + textSize * 0.22f, x + lineWidth, y + textSize * 0.22f, rule)
            }
            WatermarkStyle.RANGEFINDER -> {
                val y = if (isTop) baseline else height - margin
                val blockWidth = text.measureText(label) + textSize * 0.42f
                val x = if (isRight) anchorX - blockWidth else anchorX
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(208, 64, 54) }
                canvas.drawCircle(x + textSize * 0.18f, y - textSize * 0.34f, textSize * 0.12f, dot)
                canvas.drawText(label, x + textSize * 0.42f, y, text)
                val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (recipe.watermarkColor and 0x00ffffff) or (0xdc shl 24)
                    this.textSize = textSize * 0.58f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setShadowLayer(2f, 0f, 1f, Color.BLACK)
                }
                val subtitleText = lines.firstOrNull() ?: "RANGEFINDER"
                canvas.drawText(subtitleText, x + textSize * 0.42f, y + textSize * 0.66f, subtitle)
            }
        }
    }
}
