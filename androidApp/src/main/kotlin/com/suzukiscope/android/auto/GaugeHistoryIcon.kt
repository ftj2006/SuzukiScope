package com.suzukiscope.android.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import com.suzukiscope.ui.displayUnit
import com.suzukiscope.core.field.historyGraphRange
import com.suzukiscope.core.log.Reading
import kotlin.math.ceil
import kotlin.math.log10

/** Last 30 s of a field: one image for a single tile, or one large graph sliced across the dashboard's tile rows. */
internal object GaugeHistoryIcon {
    private const val WINDOW_MS = 30_000L
    private const val TILE_SIZE = 240
    private const val TILE_GAP = 20
    private const val COLUMNS = 5
    private const val ROWS = 2

    fun render(label: String, points: List<Reading>, unit: String, nowMs: Long, gaugeMin: Double, gaugeMax: Double, decimals: Int?): CarIcon {
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), 960f, 540f, label, points, unit, nowMs, gaugeMin, gaugeMax, decimals, 800f)
        return icon(bitmap)
    }

    fun renderTiles(label: String, points: List<Reading>, unit: String, nowMs: Long, gaugeMin: Double, gaugeMax: Double, decimals: Int?): List<List<CarIcon>> {
        val width = COLUMNS * TILE_SIZE + (COLUMNS - 1) * TILE_GAP
        val height = ROWS * TILE_SIZE + (ROWS - 1) * TILE_GAP
        val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(full), width.toFloat(), height.toFloat(), label, points, unit, nowMs, gaugeMin, gaugeMax, decimals, TILE_SIZE.toFloat())
        return (0 until ROWS).map { row ->
            (0 until COLUMNS).map { column ->
                icon(Bitmap.createBitmap(full, column * (TILE_SIZE + TILE_GAP), row * (TILE_SIZE + TILE_GAP), TILE_SIZE, TILE_SIZE))
            }
        }
    }

    private fun icon(bitmap: Bitmap) = CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()

    private fun draw(
        canvas: Canvas, width: Float, height: Float, label: String, points: List<Reading>, unit: String, nowMs: Long,
        gaugeMin: Double, gaugeMax: Double, decimals: Int?, titleWidth: Float,
    ) {
        val s = minOf(width / 960f, height / 540f)
        val left = 130f * s
        val right = width - 30f * s
        val top = 70f * s
        val bottom = height - 70f * s
        canvas.drawColor(Color.rgb(24, 29, 34))
        val windowStart = nowMs - WINDOW_MS
        val visible = points.filter { it.timestampMs in windowStart..nowMs && it.value.isFinite() }
        val values = visible.map { it.value }
        val (low, high) = historyGraphRange(gaugeMin, gaugeMax, values)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        paint.textSize = 42f * s
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        val shownUnit = displayUnit(unit)
        val current = values.lastOrNull()?.let { "${format(it, decimals ?: 1)}${if (shownUnit.isBlank()) "" else " $shownUnit"}" }.orEmpty()
        // Sliced into tiles, the name has the middle one and the value the driver's, each at full size; whole, they share a line.
        val sliced = titleWidth < width / 2
        val title = if (sliced || current.isEmpty()) label else "$label  $current"
        if (sliced && current.isNotEmpty()) {
            val value = Paint(paint).apply { textSize = 54f * s; fontFeatureSettings = "tnum" }
            val valueWidth = value.measureText(current)
            if (valueWidth > titleWidth - 24f * s) value.textSize *= (titleWidth - 24f * s) / valueWidth
            canvas.drawText(current, width - titleWidth / 2f, 54f * s, value)
        }
        val titleSize = paint.textSize
        val measuredTitle = paint.measureText(title)
        if (measuredTitle > titleWidth - 24f * s) paint.textSize *= (titleWidth - 24f * s) / measuredTitle
        canvas.drawText(title, width / 2f, 50f * s, paint)
        paint.textSize = titleSize
        paint.isFakeBoldText = false
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(69, 78, 86)
            strokeWidth = 2f * s
        }
        for (index in 0..3) {
            val y = top + (bottom - top) * index / 3f
            canvas.drawLine(left, y, right, y, grid)
        }
        val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(193, 201, 207)
            textSize = 34f * s
            textAlign = Paint.Align.RIGHT
        }
        val step = (high - low) / 3.0
        val axisDecimals = maxOf(decimals ?: 1, if (step < 1.0) ceil(-log10(step)).toInt() else 0).coerceIn(0, 6)
        val tickLabels = (0..3).map { index -> format(high - step * index, axisDecimals) }
        val widestLabel = tickLabels.maxOf { axis.measureText(it) }
        val availableAxisWidth = left - 24f * s
        if (widestLabel > availableAxisWidth) axis.textSize *= availableAxisWidth / widestLabel
        val axisOffset = -(axis.ascent() + axis.descent()) / 2f
        tickLabels.forEachIndexed { index, text ->
            val y = top + (bottom - top) * index / 3f
            canvas.drawText(text, left - 16f * s, y + axisOffset, axis)
        }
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
            val waiting = "Collecting readings"
            val waitingWidth = paint.measureText(waiting)
            if (waitingWidth > titleWidth - 24f * s) paint.textSize *= (titleWidth - 24f * s) / waitingWidth
            canvas.drawText(waiting, width / 2f, top + (bottom - top) / 3f, paint)
        }
    }

    private fun format(value: Double, decimals: Int): String = "%.${decimals.coerceIn(0, 6)}f".format(value)
}
