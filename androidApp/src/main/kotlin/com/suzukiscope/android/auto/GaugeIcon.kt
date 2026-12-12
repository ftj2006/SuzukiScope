package com.suzukiscope.android.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import com.suzukiscope.ui.displayUnit
import com.suzukiscope.ui.LimitLevel

/**
 * Renders a compact radial gauge as a bitmap for use as a Car App [GridItem]/[Row] image. The
 * Car App Library's templates (Row/Grid/Pane) can't host custom Compose drawing like the
 * phone's [com.suzukiscope.ui.Gauge] — the only way to get a gauge-like visual on Android Auto
 * is to pre-render one as a plain Android bitmap and attach it as the item's icon. The label,
 * value and max are all baked inside the arc's open centre — the GridItem itself has no title
 * of its own, since that space is better spent letting the ring fill the whole tile.
 */
object GaugeIcon {
    private const val SIZE_PX = 320
    private const val DEFAULT_START_ANGLE = 135f
    private const val SWEEP_ANGLE = 270f
    private val STALE_COLOR = Color.rgb(0x75, 0x75, 0x75)
    private val VACUUM_COLOR = Color.rgb(0x42, 0xA5, 0xF5)
    private val SHORT_PEAK_COLOR = Color.rgb(0x4F, 0xC3, 0xF7)
    // Background track after a recent limit hit, matching the phone gauge.
    private val WARNING_TRACK_COLOR = Color.rgb(0x6B, 0x4E, 0x00)
    private val CRITICAL_TRACK_COLOR = Color.rgb(0x6B, 0x1F, 0x1D)

    fun render(
        label: String,
        unit: String,
        value: Double,
        min: Double,
        max: Double,
        /** Degrees clockwise from 3 o'clock where [min] sits; see [com.suzukiscope.core.field.FieldDefinition.gaugeStartAngleDeg]. */
        startAngleDeg: Float = DEFAULT_START_ANGLE,
        peak: Double?,
        warningThreshold: Double?,
        criticalThreshold: Double?,
        decimals: Int? = null,
        stale: Boolean = false,
        shortPeak: Double? = null,
        limitHit: LimitLevel? = null,
        /** Draws numbered ticks around the whole dial at this spacing instead of just min/max text, like a real analogue gauge; see [com.suzukiscope.core.field.FieldDefinition.gaugeMajorTickInterval]. */
        majorTickInterval: Double? = null,
        /** Unlabeled ticks between the numbered ones, at this spacing. Ignored unless [majorTickInterval] is set. */
        minorTickInterval: Double? = null,
        available: Boolean = true,
        /** Numbered spacing below zero on a numbered dial (vacuum); null = same as [majorTickInterval]. */
        vacuumMajorTickInterval: Double? = null,
        /** Numbers on a numbered dial are the value divided by this (1000 for a tachometer). */
        labelDivisor: Double = 1.0,
        /** The centre value as text, e.g. "R"/"P" on an automatic's gear; null = the number. */
        valueText: ((Double) -> String)? = null,
        /** Fill and number are blue below this; pass null when there is no real reading. */
        coldThreshold: Double? = null,
    ): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = SIZE_PX * 0.095f
        val inset = stroke / 2 + 4f
        val rect = RectF(inset, inset, SIZE_PX - inset, SIZE_PX - inset)
        val radius = (SIZE_PX - inset * 2) / 2f
        val centerX = SIZE_PX / 2f
        val centerY = SIZE_PX / 2f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            color = when (limitHit) {
                LimitLevel.CRITICAL -> CRITICAL_TRACK_COLOR
                LimitLevel.WARNING -> WARNING_TRACK_COLOR
                else -> Color.argb(255, 70, 70, 70)
            }
        }
        canvas.drawArc(rect, startAngleDeg, SWEEP_ANGLE, false, trackPaint)
        if (majorTickInterval != null) {
            // A numbered dial paints its amber and red zones on the track, wherever the limits are set.
            val zonePaint = Paint(trackPaint).apply { strokeCap = Paint.Cap.BUTT }
            fun zone(from: Double, zoneColor: Int) {
                val a = ((from - min) / (max - min)).coerceIn(0.0, 1.0)
                if (a < 1.0) canvas.drawArc(rect, (startAngleDeg + SWEEP_ANGLE * a).toFloat(), (SWEEP_ANGLE * (1.0 - a)).toFloat(), false, Paint(zonePaint).apply { color = zoneColor })
            }
            warningThreshold?.let { zone(it, WARNING_TRACK_COLOR) }
            criticalThreshold?.let { zone(it, CRITICAL_TRACK_COLOR) }
        }

        val fraction = ((value - min) / (max - min)).coerceIn(0.0, 1.0)
        val color = if (stale) STALE_COLOR else colorFor(value, warningThreshold, criticalThreshold, coldThreshold)
        val valuePaint = Paint(trackPaint).apply { this.color = color }
        if (min < 0.0 && max > 0.0) {
            // Zero-origin gauge (boost): the fill grows from the 0 mark, clockwise for boost and
            // counter-clockwise (blue) for vacuum, like the phone gauge.
            val originFraction = ((0.0 - min) / (max - min)).coerceIn(0.0, 1.0)
            val fillPaint = if (fraction < originFraction && !stale) Paint(trackPaint).apply { this.color = VACUUM_COLOR } else valuePaint
            canvas.drawArc(
                rect,
                (startAngleDeg + SWEEP_ANGLE * originFraction).toFloat(),
                (SWEEP_ANGLE * (fraction - originFraction)).toFloat(),
                false,
                fillPaint,
            )
        } else {
            canvas.drawArc(rect, startAngleDeg, (SWEEP_ANGLE * fraction).toFloat(), false, valuePaint)
        }

        fun tick(at: Double, color: Int, widthFactor: Float) {
            val tickFraction = ((at - min) / (max - min)).coerceIn(0.0, 1.0)
            val angle = Math.toRadians((startAngleDeg + SWEEP_ANGLE * tickFraction).toDouble())
            val inner = radius - stroke
            val outer = radius + stroke * 0.6f
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                strokeWidth = stroke * widthFactor
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(
                centerX + inner * Math.cos(angle).toFloat(), centerY + inner * Math.sin(angle).toFloat(),
                centerX + outer * Math.cos(angle).toFloat(), centerY + outer * Math.sin(angle).toFloat(),
                tickPaint,
            )
        }

        // Same marks as the phone gauge: faint limit ticks, white outright peak, blue short-term peak.
        warningThreshold?.let { tick(it, Color.argb(140, 0xFF, 0xB3, 0x00), 0.1f) }
        criticalThreshold?.let { tick(it, Color.argb(140, 0xE5, 0x39, 0x35), 0.1f) }
        peak?.let { tick(it, Color.WHITE, 0.28f) }
        if (!stale) shortPeak?.let { tick(it, SHORT_PEAK_COLOR, 0.23f) }

        val shownUnit = displayUnit(unit).takeUnless { shortLabel(label) == "RPM" && it == "rpm" }.orEmpty()
        val text = if (available) valueText?.invoke(value) ?: formatValue(value, decimals) else "\u2013"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Readable white digits; only warning/critical recolour the number itself.
            this.color = if (stale) STALE_COLOR else alertColor(value, warningThreshold, criticalThreshold, coldThreshold) ?: Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            // Tabular digits so the number doesn't shift as individual digits change.
            fontFeatureSettings = "tnum"
            // A numbered dial keeps its value clear of the scale numbers drawn just inside the ring.
            textSize = stableValueTextSize(this, listOf(min, max), decimals, if (majorTickInterval != null) radius - stroke * 1.3f - SIZE_PX * 0.03f else radius - stroke)
        }
        // The value is centred on the dial whatever its font size (smaller on wide scales), growing up and down
        // equally; the title above and the unit below sit at fixed heights, so they line up across dials.
        val valueBaselineY = centerY + textPaint.textSize * 0.35f
        val unitBaselineY = centerY + SIZE_PX * 0.30f * 0.35f
        // A numbered dial has its scale numbers just above, so its title stays tight to the value instead.
        val titleBaselineY = if (majorTickInterval != null) valueBaselineY - textPaint.textSize else unitBaselineY - SIZE_PX * 0.30f
        canvas.drawText(text, centerX, valueBaselineY, textPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(230, 210, 210, 210)
            textAlign = Paint.Align.CENTER
            textSize = SIZE_PX * 0.10f
        }
        canvas.drawText(shortLabel(label), centerX, titleBaselineY - labelPaint.textSize * 0.2f, labelPaint)

        val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(220, 190, 190, 190)
            textAlign = Paint.Align.CENTER
            textSize = SIZE_PX * 0.085f
            fontFeatureSettings = "tnum"
        }
        if (shownUnit.isNotBlank()) {
            canvas.drawText(shownUnit, centerX, unitBaselineY + smallPaint.textSize * 1.15f, smallPaint)
        }
        if (peak != null) {
            // A small round badge in the dial's empty gap, clear of the value and the scale numbers: the bottom
            // centre on an ordinary dial, out in the corner on a boost-style one.
            val gap = com.suzukiscope.ui.gaugeGapAngleDeg(startAngleDeg, SWEEP_ANGLE)
            val badgePaint = Paint(smallPaint).apply { textSize = SIZE_PX * 0.07f; this.color = Color.WHITE }
            val badgeR = badgePaint.textSize * 1.45f
            val angle = Math.toRadians((gap ?: 90f).toDouble())
            val r = radius + stroke / 2 - badgeR - SIZE_PX * 0.01f
            val px = centerX + r * Math.cos(angle).toFloat()
            // On an ordinary dial the ring sits just below the level of the min and max labels either side of it,
            // low enough to clear the unit text above.
            val py = if (gap == null) {
                val endR = radius - stroke * 0.5f
                val labelSize = SIZE_PX * 0.062f
                centerY + endR * Math.sin(Math.toRadians(startAngleDeg.toDouble())).toFloat() + stroke * 0.5f + labelSize * 0.2f - labelSize * 0.35f + SIZE_PX * 0.03f
            } else {
                centerY + r * Math.sin(angle).toFloat()
            }
            canvas.drawCircle(px, py, badgeR, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(60, 255, 255, 255) })
            // Every badge is a peak, so the word is small and dim; the value keeps its size.
            val peakLabelPaint = Paint(badgePaint).apply {
                textSize = badgePaint.textSize * com.suzukiscope.ui.PEAK_LABEL_SCALE
                this.color = Color.rgb(0xBD, 0xBD, 0xBD)
            }
            canvas.drawText("Peak", px, py - badgePaint.textSize * 0.2f, peakLabelPaint)
            canvas.drawText(if (gap == null) formatValue(peak, decimals) else "%.1f".format(peak), px, py + badgePaint.textSize * 0.78f, badgePaint)
        }

        // Everything below sits just inside the arc; outside it the host's circular crop cuts it off.
        fun angleFor(v: Double) = Math.toRadians((startAngleDeg + SWEEP_ANGLE * ((v - min) / (max - min))).toDouble())

        if (majorTickInterval != null) {
            val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(210, 200, 200, 200)
                strokeWidth = stroke * 0.06f
                strokeCap = Paint.Cap.ROUND
            }
            val majorPaint = Paint(minorPaint).apply { strokeWidth = stroke * 0.13f; this.color = Color.WHITE }
            val scaleLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
                textSize = SIZE_PX * 0.072f
            }
            val minorInner = radius - stroke * 0.60f
            val minorOuter = radius - stroke * 0.12f
            val majorInner = radius - stroke * 0.95f
            val majorOuter = radius - stroke * 0.05f

            for (mark in com.suzukiscope.ui.dialTicks(min, max, majorTickInterval, minorTickInterval, vacuumMajorTickInterval, labelDivisor)) {
                val angle = angleFor(mark.value)
                // The vacuum side is drawn smaller: shorter, thinner ticks and a smaller font.
                val shrink = if (mark.vacuum) 0.75f else 1f
                val inner = if (mark.major) radius - stroke * 0.95f * shrink else minorInner + (if (mark.vacuum) stroke * 0.12f else 0f)
                val outer = if (mark.major) majorOuter else minorOuter
                val paint = if (!mark.major) minorPaint else if (mark.vacuum) Paint(majorPaint).apply { strokeWidth = stroke * 0.13f * shrink } else majorPaint
                canvas.drawLine(
                    centerX + inner * Math.cos(angle).toFloat(), centerY + inner * Math.sin(angle).toFloat(),
                    centerX + outer * Math.cos(angle).toFloat(), centerY + outer * Math.sin(angle).toFloat(),
                    paint,
                )
                mark.label?.let { text ->
                    val labelPaint = if (mark.vacuum) Paint(scaleLabelPaint).apply { textSize = scaleLabelPaint.textSize * 0.8f } else scaleLabelPaint
                    // Sit just inside the tick: push the label's centre in by its own half-extent along the radius.
                    val w = labelPaint.measureText(text)
                    val h = labelPaint.textSize * 0.72f
                    val extent = Math.abs(Math.cos(angle)).toFloat() * w / 2f + Math.abs(Math.sin(angle)).toFloat() * h / 2f
                    val labelRadius = inner - 2.5f - extent
                    canvas.drawText(
                        text,
                        centerX + labelRadius * Math.cos(angle).toFloat(),
                        centerY + labelRadius * Math.sin(angle).toFloat() + h / 2f,
                        labelPaint,
                    )
                }
            }
        } else {
            // Static and less important than the live numbers, so smaller.
            val scalePaint = Paint(smallPaint).apply { textSize = SIZE_PX * 0.062f; this.color = Color.argb(200, 180, 180, 180) }
            val endRadius = radius - stroke * 0.5f
            val minAngle = angleFor(min)
            val maxAngle = angleFor(max)
            // Whole numbers drop their decimals (0 and 30, 8 and 16), fractions keep theirs.
            fun endLabel(v: Double) = if (Math.abs(v - Math.rint(v)) < 1e-6) Math.rint(v).toLong().toString() else formatValue(v, decimals)
            val minText = endLabel(min)
            val maxText = endLabel(max)
            if (com.suzukiscope.ui.gaugeGapAngleDeg(startAngleDeg, SWEEP_ANGLE) == null) {
                // Ordinary dial: both labels sit on one baseline just under the arc ends, tucked slightly inward so the
                // peak tick at either end doesn't run through them; extra digits grow inward and the two mirror each other.
                val baseline = centerY + endRadius * Math.sin(minAngle).toFloat() + stroke * 0.5f + scalePaint.textSize * 0.2f
                canvas.drawText(minText, centerX + endRadius * Math.cos(minAngle).toFloat() + stroke * 0.2f, baseline, Paint(scalePaint).apply { textAlign = Paint.Align.LEFT })
                canvas.drawText(maxText, centerX + endRadius * Math.cos(maxAngle).toFloat() - stroke * 0.2f, baseline, Paint(scalePaint).apply { textAlign = Paint.Align.RIGHT })
            } else {
                canvas.drawText(
                    minText,
                    centerX + endRadius * Math.cos(minAngle).toFloat(),
                    centerY + endRadius * Math.sin(minAngle).toFloat() + scalePaint.textSize * 0.35f,
                    scalePaint,
                )
                canvas.drawText(
                    maxText,
                    centerX + endRadius * Math.cos(maxAngle).toFloat(),
                    centerY + endRadius * Math.sin(maxAngle).toFloat() + scalePaint.textSize * 0.35f,
                    scalePaint,
                )
            }
        }

        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    /** The digital clock: [time] large, with AM/PM ([half]) under it on a 12-hour phone. */
    fun clockTile(time: String, half: String?): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            fontFeatureSettings = "tnum"
            textSize = SIZE_PX * 0.34f
        }
        // Always sized for five digits, so the time doesn't change size between 9:59 and 10:00.
        val widest = paint.measureText("00:00")
        if (widest > SIZE_PX * 0.9f) paint.textSize *= SIZE_PX * 0.9f / widest
        canvas.drawText(time, SIZE_PX / 2f, SIZE_PX * 0.5f - (paint.ascent() + paint.descent()) / 2, paint)
        half?.let {
            paint.textSize = SIZE_PX * 0.14f
            canvas.drawText(it, SIZE_PX / 2f, SIZE_PX * 0.82f, paint)
        }
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    /**
     * Plain label+value tile for a text-only AA row (no dial) — e.g. fuel-trim summaries. Meant for
     * [androidx.car.app.model.GridSection.ITEM_SIZE_SMALL] tiles, so a narrow info row doesn't take
     * up much vertical space.
     */
    fun textTile(
        label: String, unit: String, value: Double?, decimals: Int?, available: Boolean = true,
        warningThreshold: Double? = null, criticalThreshold: Double? = null,
        /** The value as text, e.g. "R"/"P" on an automatic's gear; null = the number. */
        valueText: ((Double) -> String)? = null,
        coldThreshold: Double? = null,
    ): CarIcon {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val shownUnit = displayUnit(unit)
        val text = if (value != null && available) valueText?.invoke(value) ?: formatValue(value, decimals) else "\u2013"
        val centerX = SIZE_PX / 2f
        val valueBaselineY = SIZE_PX * 0.58f
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Amber and red from the field's own limits, like the dial's value.
            color = (if (value != null && available) alertColor(value, warningThreshold, criticalThreshold, coldThreshold) else null) ?: Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            fontFeatureSettings = "tnum"
            textSize = SIZE_PX * 0.30f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 210, 210, 210)
            textAlign = Paint.Align.CENTER
            textSize = SIZE_PX * 0.14f
        }
        canvas.drawText(shortLabel(label), centerX, valueBaselineY - valuePaint.textSize - labelPaint.textSize * 0.3f, labelPaint)
        canvas.drawText(text + (shownUnit.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""), centerX, valueBaselineY, valuePaint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    /**
     * One text size per gauge, sized for the widest number it can show (its scale ends, with sign),
     * so the value doesn't jump between sizes as it gains or loses a digit or a minus sign.
     */
    private fun stableValueTextSize(paint: Paint, values: List<Double>, decimals: Int?, innerRadius: Float): Float {
        val base = SIZE_PX * 0.30f
        paint.textSize = base
        // Without fixed decimals a value can show one decimal place (e.g. "10.2%"), so measure the ends that way too.
        val widest = values.maxOf { paint.measureText(formatValue(it, decimals ?: 1)) }
        val available = innerRadius * 2f * 0.8f
        return if (widest > available) base * available / widest else base
    }

    private fun alertColor(value: Double, warningThreshold: Double?, criticalThreshold: Double?, coldThreshold: Double?): Int? = when {
        criticalThreshold != null && value >= criticalThreshold -> Color.rgb(0xE5, 0x39, 0x35)
        warningThreshold != null && value >= warningThreshold -> Color.rgb(0xFF, 0xB3, 0x00)
        coldThreshold != null && value < coldThreshold -> VACUUM_COLOR
        else -> null
    }

    /** A few common labels shortened to fit the gauge; anything else is just truncated. */
    private val SHORT_LABELS = mapOf(
        "Engine RPM" to "RPM",
        "Oil Temperature" to "Oil",
        "Water Temperature" to "Water",
        "Boost (absolute)" to "Boost abs",
        "Boost (relative)" to "Boost",
        "Throttle Position" to "TPS",
        "Battery Voltage" to "Batt",
    )

    fun shortLabel(label: String): String = SHORT_LABELS[label] ?: label.take(8)

    /**
     * Wi-Fi-signal glyph for the connect/disconnect ActionStrip action — a distinct silhouette
     * from [loggingStatusIcon]'s plain dot, since the car host re-tints action icons to a single
     * colour (custom RGB hues don't survive), so shape is the only reliable way to tell the two
     * ActionStrip buttons apart at a glance. A diagonal slash marks "disconnected", matching the
     * familiar "no Wi-Fi" convention rather than relying on subtler alpha/boldness differences.
     */
    fun connectionStatusIcon(connected: Boolean): CarIcon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = size / 2f
        val cy = size * 0.78f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.1f
            strokeCap = Paint.Cap.ROUND
            color = Color.WHITE
        }
        // Concentric arcs about the dot, sized so the outer one (plus stroke) stays inside the bitmap.
        for (r in listOf(size * 0.6f, size * 0.36f)) {
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 225f, 90f, false, paint)
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        canvas.drawCircle(cx, cy, size * 0.075f, dotPaint)
        if (!connected) {
            val slashPaint = Paint(paint).apply { strokeWidth = size * 0.09f }
            canvas.drawLine(size * 0.14f, size * 0.14f, size * 0.86f, size * 0.86f, slashPaint)
        }
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    fun testDataIcon(): CarIcon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = size * 0.1f
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.36f, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.52f
        paint.isFakeBoldText = true
        canvas.drawText("T", size / 2f, size * 0.68f, paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    /** Fully transparent tile used to pad and centre rows of gauges in the car grid. */
    fun blankIcon(): CarIcon = blank

    private val blank: CarIcon by lazy {
        CarIcon.Builder(IconCompat.createWithBitmap(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))).build()
    }

    /** Small icon-only status indicator (filled = recording, hollow ring = not) for the ActionStrip. */
    fun loggingStatusIcon(logging: Boolean): CarIcon = dotIcon(logging, Color.WHITE)

    /**
     * Recording indicator that flashes: alternates a red-tinted filled dot with a hollow ring.
     * The shape change keeps it visibly flashing on hosts that ignore the tint.
     */
    fun recordingFlashIcon(on: Boolean): CarIcon = if (on) {
        CarIcon.Builder(dotIcon(true, Color.WHITE).icon!!)
            .setTint(androidx.car.app.model.CarColor.RED)
            .build()
    } else {
        dotIcon(false, Color.WHITE)
    }

    /** Three-dot "more actions" toggle for the AA quick-actions menu; filled when expanded. */
    fun moreActionsIcon(expanded: Boolean): CarIcon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val r = size * 0.07f
        val cy = size / 2f
        for (cx in listOf(size * 0.28f, size * 0.5f, size * 0.72f)) {
            canvas.drawCircle(cx, cy, r, paint)
        }
        val icon = IconCompat.createWithBitmap(bitmap)
        return if (expanded) {
            CarIcon.Builder(icon).setTint(androidx.car.app.model.CarColor.PRIMARY).build()
        } else {
            CarIcon.Builder(icon).build()
        }
    }

    /** "Clear codes" action icon: a ring with a cross through it. */
    fun clearCodesIcon(): CarIcon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = size * 0.1f
            strokeCap = Paint.Cap.ROUND
        }
        val margin = size * 0.18f
        canvas.drawOval(margin, margin, size - margin, size - margin, paint)
        val crossMargin = size * 0.32f
        canvas.drawLine(crossMargin, crossMargin, size - crossMargin, size - crossMargin, paint)
        canvas.drawLine(size - crossMargin, crossMargin, crossMargin, size - crossMargin, paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun dotIcon(active: Boolean, activeColor: Int): CarIcon {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (active) activeColor else Color.WHITE
            style = if (active) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = size * 0.12f
        }
        val margin = size * 0.15f
        canvas.drawOval(margin, margin, size - margin, size - margin, paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun formatValue(v: Double, decimals: Int?): String = when {
        decimals != null -> "%.${decimals}f".format(v)
        v == v.toLong().toDouble() -> v.toLong().toString()
        else -> "%.1f".format(v)
    }

    // Without thresholds the gauge stays green so orange/red always mean a set limit.
    private fun colorFor(value: Double, warningThreshold: Double?, criticalThreshold: Double?, coldThreshold: Double?): Int = when {
        criticalThreshold != null && value >= criticalThreshold -> Color.rgb(0xE5, 0x39, 0x35)
        warningThreshold != null && value >= warningThreshold -> Color.rgb(0xFF, 0xB3, 0x00)
        coldThreshold != null && value < coldThreshold -> VACUUM_COLOR
        else -> Color.rgb(0x43, 0xA0, 0x47)
    }
}
