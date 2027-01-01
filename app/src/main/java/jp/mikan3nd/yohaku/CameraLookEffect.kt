package jp.mikan3nd.yohaku

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.camera.core.CameraEffect
import androidx.camera.effects.OverlayEffect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owns the CameraX overlay processor and its dedicated GL/callback thread. */
internal class CameraLookEffectHandle(
    val cameraEffect: OverlayEffect,
    private val worker: HandlerThread,
) : AutoCloseable {
    @Volatile private var closed = false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { cameraEffect.close() }
        worker.quitSafely()
    }
}

/**
 * Creates a small, real-time Canvas treatment for CameraX preview/video outputs.
 * Full tone curves, imported LUTs, and photo-resolution rendering remain in PhotoProcessor.
 */
internal fun createCameraLookEffect(
    preset: () -> PhotoLookPreset,
    targets: Int,
    onError: (Throwable) -> Unit,
): CameraLookEffectHandle {
    val worker = HandlerThread("yohaku-camera-effects").apply { start() }
    val effect = try {
        OverlayEffect(
            targets,
            0,
            Handler(worker.looper),
        ) { error -> Handler(Looper.getMainLooper()).post { onError(error) } }
    } catch (error: Throwable) {
        worker.quitSafely()
        throw error
    }

    val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    var vignetteWidth = 0
    var vignetteHeight = 0
    var vignetteAlpha = -1
    val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 154, 77)
        typeface = android.graphics.Typeface.create("sans-serif-mono", android.graphics.Typeface.BOLD)
        setShadowLayer(2.5f, 1f, 1f, Color.BLACK)
    }
    val dateText = SimpleDateFormat("yy MM dd", Locale.US).format(Date())

    effect.setOnDrawListener { frame ->
        val canvas = frame.overlayCanvas
        val look = preset()
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val tint = when (look) {
            PhotoLookPreset.NATURAL -> null
            PhotoLookPreset.FILM_35MM -> Color.argb(34, 255, 220, 183)
            PhotoLookPreset.CCD_Y2K -> Color.argb(38, 166, 207, 255)
            PhotoLookPreset.SOFT_KOREAN -> Color.argb(28, 255, 226, 202)
            PhotoLookPreset.CINEMATIC -> Color.argb(24, 25, 104, 131)
            PhotoLookPreset.DREAMY -> Color.argb(34, 255, 192, 219)
            PhotoLookPreset.VHS -> Color.argb(24, 80, 55, 145)
            PhotoLookPreset.RANGEFINDER -> Color.argb(27, 255, 226, 184)
        }
        if (tint != null) canvas.drawColor(tint, PorterDuff.Mode.SRC_OVER)

        val dotCount = when (look) {
            PhotoLookPreset.NATURAL -> 0
            PhotoLookPreset.FILM_35MM -> 760
            PhotoLookPreset.CCD_Y2K -> 440
            PhotoLookPreset.SOFT_KOREAN -> 60
            PhotoLookPreset.CINEMATIC -> 160
            PhotoLookPreset.DREAMY -> 40
            PhotoLookPreset.VHS -> 680
            PhotoLookPreset.RANGEFINDER -> 300
        }
        drawGrain(canvas, grainPaint, dotCount, System.nanoTime() / 33_000_000L)

        val edgeShade = when (look) {
            PhotoLookPreset.NATURAL -> 0
            PhotoLookPreset.FILM_35MM -> 90
            PhotoLookPreset.CCD_Y2K -> 48
            PhotoLookPreset.SOFT_KOREAN -> 8
            PhotoLookPreset.CINEMATIC -> 56
            PhotoLookPreset.DREAMY -> 0
            PhotoLookPreset.VHS -> 14
            PhotoLookPreset.RANGEFINDER -> 66
        }
        if (edgeShade > 0 && canvas.width > 0 && canvas.height > 0) {
            if (vignetteWidth != canvas.width || vignetteHeight != canvas.height || vignetteAlpha != edgeShade) {
                val radius = kotlin.math.hypot(canvas.width.toDouble(), canvas.height.toDouble()).toFloat() * 0.72f
                vignettePaint.shader = RadialGradient(
                    canvas.width / 2f, canvas.height / 2f, radius,
                    intArrayOf(Color.TRANSPARENT, Color.argb(edgeShade, 0, 0, 0)),
                    floatArrayOf(0.38f, 1f), Shader.TileMode.CLAMP,
                )
                vignetteWidth = canvas.width
                vignetteHeight = canvas.height
                vignetteAlpha = edgeShade
            }
            canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), vignettePaint)
        }

        if (look == PhotoLookPreset.CCD_Y2K || look == PhotoLookPreset.VHS) {
            datePaint.textSize = (minOf(canvas.width, canvas.height) * 0.042f).coerceIn(16f, 42f)
            val margin = datePaint.textSize * 0.72f
            canvas.drawText(dateText, canvas.width - margin - datePaint.measureText(dateText), canvas.height - margin, datePaint)
        }
        true
    }
    return CameraLookEffectHandle(effect, worker)
}

private fun drawGrain(canvas: Canvas, paint: Paint, count: Int, frame: Long) {
    if (count <= 0 || canvas.width <= 0 || canvas.height <= 0) return
    val width = canvas.width.toFloat()
    val height = canvas.height.toFloat()
    for (index in 0 until count) {
        val xNoise = grainHash(index * 2, frame)
        val yNoise = grainHash(index * 2 + 1, frame)
        val bright = grainHash(index + 7919, frame) > 0.5f
        paint.color = if (bright) Color.argb(72, 255, 246, 226) else Color.argb(64, 10, 13, 20)
        canvas.drawCircle(xNoise * width, yNoise * height, 1.15f, paint)
    }
}

private fun grainHash(index: Int, frame: Long): Float {
    var value = index * 0x1f123bb5 + frame.toInt() * 0x5f356495 + 0x6d2b79f5
    value = (value xor (value ushr 16)) * 0x7feb352d
    value = (value xor (value ushr 15)) * 0x846ca68b.toInt()
    value = value xor (value ushr 16)
    return (value.toLong() and 0xffffffffL).toFloat() / 4_294_967_296f
}
