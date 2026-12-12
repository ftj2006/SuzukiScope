package com.suzukiscope.android.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import com.suzukiscope.core.gforce.GPoint
import com.suzukiscope.core.gforce.G_METER_RANGE
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Car-screen bitmap of the phone's [com.suzukiscope.ui.GMeter], kept inside the host's circular crop. */
object GMeterIcon {
    private const val SIZE_PX = 320
    private val RING_COLOR = Color.rgb(0x46, 0x46, 0x46)
    private val TRAIL_COLOR = Color.rgb(0x4F, 0xC3, 0xF7)
    private val DOT_COLOR = Color.rgb(0x43, 0xA0, 0x47)
    private val STALE_COLOR = Color.rgb(0x75, 0x75, 0x75)

    fun render(lateral: Double?, longitudinal: Double?, trail: List<GPoint>, envelope: List<Double>, stale: Boolean): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = SIZE_PX / 2f
        val radius = SIZE_PX / 2f - 8f
        val line = SIZE_PX * 0.012f
        fun x(point: GPoint) = scaled(point).first.let { centre + it * radius }
        fun y(point: GPoint) = scaled(point).second.let { centre - it * radius }

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = line; color = RING_COLOR }
        var ring = 0.5
        while (ring <= G_METER_RANGE + 1e-9) {
            canvas.drawCircle(centre, centre, (radius * ring / G_METER_RANGE).toFloat(), ringPaint)
            ring += 0.5
        }
        canvas.drawLine(centre - radius, centre, centre + radius, centre, ringPaint)
        canvas.drawLine(centre, centre - radius, centre, centre + radius, ringPaint)

        if (envelope.any { it > 0 }) {
            val outline = Path()
            envelope.forEachIndexed { index, magnitude ->
                val angle = (index + 0.5) / envelope.size * 2 * PI
                val point = GPoint(magnitude * cos(angle), magnitude * sin(angle))
                if (index == 0) outline.moveTo(x(point), y(point)) else outline.lineTo(x(point), y(point))
            }
            outline.close()
            canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = line * 1.4f
                color = Color.argb(160, 255, 255, 255)
            })
        }

        if (!stale) {
            trail.zipWithNext().forEachIndexed { index, (from, to) ->
                val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = line * 2.5f
                    strokeCap = Paint.Cap.ROUND
                    color = TRAIL_COLOR
                    alpha = ((index + 1f) / trail.size * 200).toInt()
                }
                canvas.drawLine(x(from), y(from), x(to), y(to), trailPaint)
            }
        }
        if (lateral != null) {
            val dot = GPoint(lateral, longitudinal ?: 0.0)
            canvas.drawCircle(x(dot), y(dot), SIZE_PX * 0.055f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (stale) STALE_COLOR else DOT_COLOR
            })
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 210, 210, 210)
            textAlign = Paint.Align.CENTER
            textSize = SIZE_PX * 0.085f
            fontFeatureSettings = "tnum"
        }
        // A dark plate behind each caption so the rings and crosshair don't run through the text.
        val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 24, 28, 40) }
        fun caption(text: String, baseline: Float) {
            val half = textPaint.measureText(text) / 2 + SIZE_PX * 0.02f
            canvas.drawRoundRect(centre - half, baseline - textPaint.textSize * 0.95f, centre + half, baseline + textPaint.textSize * 0.3f, 8f, 8f, plate)
            canvas.drawText(text, centre, baseline, textPaint)
        }
        caption("G-meter", centre - radius * 0.62f)
        val peak = envelope.maxOrNull()?.takeIf { it > 0 }
        caption("Max ${peak?.let { "%.2f".format(it) } ?: "\u2013"} g", centre + radius * 0.66f)

        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun scaled(point: GPoint): Pair<Float, Float> {
        val (right, up) = point.onScreen()
        var x = right / G_METER_RANGE
        var y = up / G_METER_RANGE
        val distance = hypot(x, y)
        if (distance > 1) { x /= distance; y /= distance }
        return x.toFloat() to y.toFloat()
    }
}
