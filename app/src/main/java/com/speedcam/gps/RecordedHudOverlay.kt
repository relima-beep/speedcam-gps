package com.speedcam.gps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import java.util.Locale

data class SpeedCamHudSample(
    val elapsedMs: Long,
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Double,
    val gForce: Float,
)

/** Timestamped speed, GPS, G-force and road-map layer burned into the finished MP4. */
@androidx.media3.common.util.UnstableApi
class RecordedHudOverlay(
    private val samples: List<SpeedCamHudSample>,
    private val roadMap: Bitmap?,
) : BitmapOverlay() {
    private val settings = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, -0.83f)
        .setOverlayFrameAnchor(0f, -1f)
        .setScale(2.35f, 1.25f)
        .build()
    private var lastSampleIndex = Int.MIN_VALUE
    private var currentBitmap: Bitmap? = null
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC111318.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 31f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE3E5E9.toInt()
        textSize = 18f
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF4052.toInt() }
    private val mapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val elapsed = presentationTimeUs / 1000L
        val index = samples.indexOfLast { it.elapsedMs <= elapsed }.coerceAtLeast(0)
        if (index == lastSampleIndex && currentBitmap != null) return currentBitmap!!

        val next = Bitmap.createBitmap(640, 144, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(next)
        canvas.drawRoundRect(RectF(2f, 2f, 638f, 142f), 20f, 20f, backgroundPaint)
        roadMap?.takeUnless { it.isRecycled }?.let {
            canvas.drawBitmap(it, null, RectF(12f, 12f, 132f, 132f), mapPaint)
        }
        canvas.drawCircle(72f, 72f, 5f, accentPaint)
        val sample = samples.getOrNull(index)
        val speed = sample?.let { String.format(Locale.US, "%.0f km/h", it.speedKmh) } ?: "-- km/h"
        val coordinates = sample?.let { String.format(Locale.US, "GPS  %.5f, %.5f", it.latitude, it.longitude) } ?: "GPS väntar på position"
        val gForce = sample?.let { String.format(Locale.US, "G  %.2f", it.gForce) } ?: "G  --"
        canvas.drawText(speed, 152f, 55f, textPaint)
        canvas.drawText(coordinates, 154f, 87f, secondaryPaint)
        canvas.drawText(gForce, 154f, 117f, secondaryPaint)
        currentBitmap?.recycle()
        currentBitmap = next
        lastSampleIndex = index
        return next
    }

    override fun release() {
        currentBitmap?.recycle()
        currentBitmap = null
        roadMap?.recycle()
    }
}
