package com.suzukiscope.android.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.cos
import kotlin.math.sin

/** Car-screen bitmap of the phone's [com.suzukiscope.ui.PowerTorqueGauge]: power outside, torque inside. */
object PowerTorqueIcon {
    private const val SIZE_PX = 320
    private const val START = 135f
    private const val SWEEP = 270f
    private val TRACK = Color.rgb(0x3A, 0x3A, 0x3A)
    private val POWER = Color.rgb(0xFF, 0xB3, 0x00)
    private val TORQUE = Color.rgb(0x42, 0xA5, 0xF5)
    private val STALE = Color.rgb(0x75, 0x75, 0x75)

    fun render(
        powerKw: Double?, torqueNm: Double?, powerMax: Double, torqueMax: Double,
        powerPeak: Double?, torquePeak: Double?, bestPowerKw: Double?, bestTorqueNm: Double?, stale: Boolean,
    ): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = SIZE_PX / 2f
        // Inside the host's circular crop.
        val outerStroke = SIZE_PX * 0.075f
        val innerStroke = SIZE_PX * 0.06f
        val outer = SIZE_PX / 2f - outerStroke / 2 - 10f
        val inner = outer - outerStroke * 1.6f
        fun arc(radius: Float, stroke: Float, fraction: Double?, color: Int) {
            val rect = RectF(centre - radius, centre - radius, centre + radius, centre + radius)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
            canvas.drawArc(rect, START, SWEEP, false, paint.apply { this.color = TRACK })
            val f = (fraction ?: 0.0).coerceIn(0.0, 1.0).toFloat()
            if (f > 0f) canvas.drawArc(rect, START, SWEEP * f, false, paint.apply { this.color = if (stale) STALE else color })
        }
        fun tick(radius: Float, stroke: Float, fraction: Double, color: Int) {
            val angle = Math.toRadians((START + SWEEP * fraction.coerceIn(0.0, 1.0)).toDouble())
            val from = radius - stroke * 0.8f
            val to = radius + stroke * 0.8f
            canvas.drawLine(
                centre + from * cos(angle).toFloat(), centre + from * sin(angle).toFloat(),
                centre + to * cos(angle).toFloat(), centre + to * sin(angle).toFloat(),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = stroke * 0.3f; strokeCap = Paint.Cap.ROUND },
            )
        }
        arc(outer, outerStroke, powerKw?.div(powerMax), POWER)
        arc(inner, innerStroke, torqueNm?.div(torqueMax), TORQUE)
        val faint = Color.argb(90, 255, 255, 255)
        bestPowerKw?.let { tick(outer, outerStroke, it / powerMax, faint) }
        bestTorqueNm?.let { tick(inner, innerStroke, it / torqueMax, faint) }
        powerPeak?.let { tick(outer, outerStroke, it / powerMax, Color.WHITE) }
        torquePeak?.let { tick(inner, innerStroke, it / torqueMax, Color.WHITE) }

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
        canvas.drawText(powerKw?.let { "%.0f".format(it) } ?: "–", centre, centre + SIZE_PX * 0.02f,
            text.apply { color = Color.WHITE; textSize = SIZE_PX * 0.2f })
        canvas.drawText("kW", centre, centre + SIZE_PX * 0.1f, text.apply { color = POWER; textSize = SIZE_PX * 0.07f })
        canvas.drawText(torqueNm?.let { "%.0f Nm".format(it) } ?: "– Nm", centre, centre + SIZE_PX * 0.21f,
            text.apply { color = TORQUE; textSize = SIZE_PX * 0.09f })
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }
}
