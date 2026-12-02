package com.suzukiscope.android.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import com.suzukiscope.core.log.Reading
import kotlin.math.max

/** Last 30 s of a field: one image for a single tile, or one large graph sliced across the dashboard's tile rows. */
internal object GaugeHistoryIcon {
    private const val WINDOW_MS = 30_000L
    private const val MOSAIC_WIDTH = 1200

    fun render(label: String, points: List<Reading>, unit: String, nowMs: Long): CarIcon {
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), 960f, 540f, label, points, unit, nowMs)
        return icon(bitmap)
    }

    /** One square tile per slot; each row spans the full width, as the dashboard's grid rows do. */
    fun renderTiles(label: String, points: List<Reading>, unit: String, nowMs: Long, rowWidths: List<Int>): List<List<CarIcon>> {
        val sides = rowWidths.map { MOSAIC_WIDTH / it }
        val full = Bitmap.createBitmap(MOSAIC_WIDTH, sides.sum(), Bitmap.Config.ARGB_8888)
        draw(Canvas(full), MOSAIC_WIDTH.toFloat(), sides.sum().toFloat(), label, points, unit, nowMs)
        var top = 0
        return rowWidths.mapIndexed { row, count ->
            val side = sides[row]
            (0 until count).map { icon(Bitmap.createBitmap(full, it * side, top, side, side)) }.also { top += side }
        }
    }

    private fun icon(bitmap: Bitmap) = CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()

    private fun draw(canvas: Canvas, width: Float, height: Float, label: String, points: List<Reading>, unit: String, nowMs: Long) {
        val s = minOf(width / 960f, height / 540f)
        val left = 130f * s
        val right = width - 30f * s
        val top = 70f * s
        val bottom = height - 70f * s
        canvas.drawColor(Color.rgb(24, 29, 34))
        val windowStart = nowMs - WINDOW_MS
        val visible = points.filter { it.timestampMs in windowStart..nowMs }
        val values = visible.map { it.value }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        paint.textSize = 42f * s
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        val current = values.lastOrNull()?.let { "  ${format(it)} $unit" }.orEmpty()
        canvas.drawText(label.take(28) + current, width / 2f, 50f * s, paint)
        paint.isFakeBoldText = false
        val dataMin = values.minOrNull() ?: 0.0
        val dataMax = values.maxOrNull() ?: 1.0
        val span = (dataMax - dataMin).takeIf { it > 0.0 } ?: max(1.0, kotlin.math.abs(dataMax) * 0.1)
        val low = dataMin - span * 0.1
        val high = dataMax + span * 0.1
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(69, 78, 86)
            strokeWidth = 2f * s
        }
        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4f
            canvas.drawLine(left, y, right, y, grid)
        }
        val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(193, 201, 207)
            textSize = 34f * s
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(format(high), left - 16f * s, top + 12f * s, axis)
        canvas.drawText(format((high + low) / 2), left - 16f * s, (top + bottom) / 2 + 12f * s, axis)
        canvas.drawText(format(low), left - 16f * s, bottom + 12f * s, axis)
        axis.textAlign = Paint.Align.LEFT
        canvas.drawText("-30 s", left, height - 22f * s, axis)
        axis.textAlign = Paint.Align.RIGHT
        canvas.drawText("Now", right, height - 22f * s, axis)

        if (visible.size >= 2 && high > low) {
            fun x(reading: Reading) = left + (reading.timestampMs - windowStart).toFloat() / WINDOW_MS * (right - left)
            fun y(reading: Reading) = bottom - ((reading.value - low) / (high - low)).toFloat() * (bottom - top)
            val path = Path()
            visible.forEachIndexed { index, reading ->
                if (index == 0) path.moveTo(x(reading), y(reading)) else path.lineTo(x(reading), y(reading))
            }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(79, 195, 247)
                strokeWidth = 8f * s
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                style = Paint.Style.STROKE
            }
            canvas.drawPath(path, line)
            canvas.drawCircle(x(visible.last()), y(visible.last()), 11f * s, paint)
        } else {
            paint.color = Color.rgb(193, 201, 207)
            canvas.drawText("Collecting recent readings", width / 2f, height / 2f, paint)
        }
    }

    private fun format(value: Double): String = "%.1f".format(value)
}
