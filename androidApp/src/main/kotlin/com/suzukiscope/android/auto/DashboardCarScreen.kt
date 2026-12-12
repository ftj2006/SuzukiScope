package com.suzukiscope.android.auto

import androidx.activity.OnBackPressedCallback
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.ScreenManager
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.OnClickListener
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridSection
import androidx.car.app.model.SectionedItemTemplate
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.suzukiscope.android.AppState
import com.suzukiscope.android.transport.findBondedElm327Device
import com.suzukiscope.core.gforce.GForceFieldIds
import com.suzukiscope.core.gforce.gTrail
import com.suzukiscope.core.layout.Placement
import com.suzukiscope.core.layout.TileSize
import com.suzukiscope.core.layout.arrange
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val REFRESH_MS = 150L
private const val PERF_WINDOW_MS = 10_000L
private const val JITTER_FRACTION = 0.02
private const val JITTER_BLEND = 0.5

// Tiles per row the host uses for ITEM_SIZE_LARGE on the tested head unit; it isn't queryable.
internal const val HOST_COLUMNS = 5

/**
 * Grid slots (gauge index, or null for an invisible spacer) that spread [count] gauges evenly
 * over the rows they need and centre each row, e.g. 6 across 5 columns -> _ 0 1 2 _ / _ 3 4 5 _.
 */
internal fun centredSlots(count: Int, columns: Int): List<Int?> {
    if (count == 0) return emptyList()
    val rows = (count + columns - 1) / columns
    val slots = ArrayList<Int?>()
    var next = 0
    for (row in 0 until rows) {
        val inRow = count / rows + if (row < count % rows) 1 else 0
        val left = (columns - inRow) / 2
        repeat(left) { slots.add(null) }
        repeat(inRow) { slots.add(next++) }
        if (row < rows - 1) repeat(columns - inRow - left) { slots.add(null) }
    }
    return slots
}

/**
 * Android Auto dashboard: rows of gauges laid out from the Config tab's Android Auto rows,
 * mirroring whichever fields are enabled on the phone (configuration only happens on the phone;
 * this screen just shows the result), plus floating Connect and Record buttons, backed by the
 * same app-wide AppState the phone Activity uses.
 */
class DashboardCarScreen(carContext: CarContext) : Screen(carContext) {
    private var graphFieldId by mutableStateOf<String?>(null)
    private val graphBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            showGraph(null)
        }
    }

    init {
        carContext.onBackPressedDispatcher.addCallback(this, graphBackCallback)
        // Car head unit resolution/density varies a lot and isn't knowable from a photo of the
        // screen, so log it once per connection to size the grid layout from real numbers instead
        // of guessing — see android-auto-crash.log (AutoCrashLog) on the phone.
        val metrics = carContext.resources.displayMetrics
        com.suzukiscope.android.AutoCrashLog.append(
            "Android Auto screen: ${metrics.widthPixels}x${metrics.heightPixels}px, " +
                "density=${metrics.density} (${metrics.densityDpi}dpi)",
        )
    }

    // A single poll cycle emits one value per enabled field in quick succession (a handful of
    // milliseconds apart) even though it was one real request/response — invalidating on every
    // one of those would rebuild the whole template (re-rendering all 6 gauge bitmaps) up to 6x
    // more than needed and make the car host's redraw noticeably laggy. This coalesces bursts of
    // updates into at most one redraw per REFRESH_MS.
    private var dirty = false
    private var flashOn = true

    // Redraw statistics, written to the connection log every PERF_WINDOW_MS as an "AA PERF" line.
    private var invalidatedAt = 0L
    private var invalidations = 0
    private var redraws = 0
    private var buildTotalMs = 0L
    private var buildMaxMs = 0L
    private var waitTotalMs = 0L
    private var waitMaxMs = 0L
    private var windowStart = 0L

    /** [waited] is how long the host took to ask for the template after we invalidated. */
    private fun recordRedraw(start: Long, waited: Long?) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (windowStart == 0L) windowStart = start
        val build = now - start
        redraws++
        buildTotalMs += build
        buildMaxMs = maxOf(buildMaxMs, build)
        waited?.let { waitTotalMs += it; waitMaxMs = maxOf(waitMaxMs, it) }
        if (now - windowStart < PERF_WINDOW_MS) return
        AppState.dashboardViewModel.logConnectionEvent(
            "AA PERF ${(now - windowStart) / 1000.0}s: $redraws redraws for $invalidations requests (every $REFRESH_MS ms); " +
                "build avg ${buildTotalMs / redraws} ms max $buildMaxMs ms; host wait avg ${waitTotalMs / redraws} ms max $waitMaxMs ms",
        )
        invalidations = 0
        redraws = 0
        buildTotalMs = 0
        buildMaxMs = 0
        waitTotalMs = 0
        waitMaxMs = 0
        windowStart = now
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                lifecycleScope.launch {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        launch { AppState.connectionStatus.collect { dirty = true } }
                        launch { AppState.indicator.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.values.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.fields.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.autoLayout.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.peaks.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.staleFields.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.powerReductionHeldAge.collect { dirty = true } }
                        launch { AppState.dashboardViewModel.isLogging.collect { dirty = true } }
                        launch {
                            AppState.dashboardViewModel.coldEngineWarnings.collect {
                                CarToast.makeText(carContext, "Engine cold", CarToast.LENGTH_LONG).show()
                            }
                        }
                        launch {
                            AppState.dashboardViewModel.recordingNotices.collect {
                                CarToast.makeText(carContext, it, CarToast.LENGTH_LONG).show()
                            }
                        }
                        launch {
                            AppState.recordingSaved.collect { path ->
                                CarToast.makeText(carContext, "Recording saved: $path", CarToast.LENGTH_LONG).show()
                            }
                        }
                        launch {
                            var tick = 0
                            var clock = ""
                            while (true) {
                                delay(REFRESH_MS)
                                // The clock gauge moves on even when no readings arrive.
                                if (AppState.dashboardViewModel.dashboardFields().any { it.isClock }) {
                                    val time = com.suzukiscope.ui.ClockText.line()
                                    if (time != clock) { clock = time; dirty = true }
                                }
                                // Flash toggles every 600 ms regardless of the refresh interval.
                                if (AppState.dashboardViewModel.isLogging.value && ++tick % (600L / REFRESH_MS).toInt() == 0) {
                                    flashOn = !flashOn
                                    dirty = true
                                }
                                // Short-term peaks fall and halos expire between readings too.
                                if (AppState.dashboardViewModel.markers.animating()) dirty = true
                                if (dirty) {
                                    dirty = false
                                    if (invalidatedAt == 0L) invalidatedAt = android.os.SystemClock.elapsedRealtime()
                                    invalidations++
                                    invalidate()
                                }
                            }
                        }
                    }
                }
            }
        })
    }

    override fun onGetTemplate(): Template = try {
        val start = android.os.SystemClock.elapsedRealtime()
        val waited = if (invalidatedAt > 0L) start - invalidatedAt else null
        invalidatedAt = 0L
        buildTemplate().also { recordRedraw(start, waited) }
    } catch (e: Throwable) {
        com.suzukiscope.android.AutoCrashLog.append("Android Auto dashboard template failed", e)
        androidx.car.app.model.MessageTemplate.Builder("Android Auto dashboard failed. See Debug logs on the phone.")
            .setTitle("SuzukiScope")
            .setHeaderAction(Action.APP_ICON)
            .build()
    }

    private fun buildTemplate(): Template {
        // Only gauges in a row are on the dashboard; parked ones aren't shown.
        val fields = AppState.dashboardViewModel.dashboardFields()
        if (graphFieldId != null && fields.none { it.id == graphFieldId }) {
            graphFieldId = null
            graphBackCallback.isEnabled = false
        }
        val values = AppState.dashboardViewModel.values.value
        val peaks = AppState.dashboardViewModel.peaks.value
        val staleFields = AppState.dashboardViewModel.staleFields.value
        val isLogging = AppState.dashboardViewModel.isLogging.value
        val isConnected = AppState.dashboardViewModel.isUsingHardwareSource()
        val connectionIcon = when {
            AppState.usesTestData() -> GaugeIcon.testDataIcon()
            AppState.usesBluetooth() -> CarIcon.Builder(IconCompat.createWithResource(carContext, com.suzukiscope.android.R.drawable.ic_bluetooth)).build()
            else -> GaugeIcon.connectionStatusIcon(isConnected)
        }
        val markers = AppState.dashboardViewModel.markers
        val timestampedHistory = AppState.dashboardViewModel.timestampedHistory.value
        val now = com.suzukiscope.core.session.currentTimeMillis()

        val autoLayout = AppState.dashboardViewModel.autoLayout.value
        fun rowSizeOf(field: com.suzukiscope.core.field.FieldDefinition) = field.autoRow?.let { autoLayout.rows.getOrNull(it)?.size }

        val itemListBuilder = ItemList.Builder()
        val gaugeItems = fields.map { field ->
            GridItem.Builder()
                // No title (optional since car-app 1.7): the label is baked into the GaugeIcon/textTile bitmap.
                .setImage(
                    if (field.isClock) {
                        com.suzukiscope.ui.ClockText.parts().let { (time, half) -> GaugeIcon.clockTile(time, half) }
                    } else if (rowSizeOf(field) == TileSize.TEXT) {
                        GaugeIcon.textTile(
                            AppState.dashboardViewModel.gaugeLabel(field, compact = true),
                            field.unit,
                            values[field.id],
                            field.decimals,
                            available = field.derivedMetric == null || field.id in values,
                            warningThreshold = field.warningThreshold,
                            criticalThreshold = field.criticalThreshold,
                            valueText = { com.suzukiscope.ui.valueText(field, it) },
                            coldThreshold = field.coldThreshold,
                        )
                    } else if (graphFieldId == field.id) {
                        GaugeHistoryIcon.render(field.label, timestampedHistory[field.id].orEmpty(), field.unit, now, field.gaugeMin, field.gaugeMax, field.decimals)
                    } else if (field.id == com.suzukiscope.core.session.PowerTorqueGauge.ID) {
                        val torqueId = com.suzukiscope.core.session.PowerTorqueGauge.TORQUE_ID
                        val best = AppState.dashboardViewModel.vehicleVin.value?.let { AppState.dashboardViewModel.pullLog.value.bestFor(it) }
                        PowerTorqueIcon.render(
                            values[field.id], values[torqueId], field.gaugeMax,
                            AppState.dashboardViewModel.registry.get(torqueId)?.gaugeMax ?: 350.0,
                            peaks[field.id], peaks[torqueId], best?.peakPowerKw, best?.peakTorqueNm,
                            field.id in staleFields,
                        )
                    } else if (field.isGForceMeter) {
                        GMeterIcon.render(
                            values[field.id],
                            values[GForceFieldIds.LONGITUDINAL],
                            gTrail(timestampedHistory[field.id].orEmpty(), timestampedHistory[GForceFieldIds.LONGITUDINAL].orEmpty()),
                            AppState.dashboardViewModel.gMeterEnvelope.value,
                            field.id in staleFields,
                        )
                    } else GaugeIcon.render(
                        if (field.hideTitle) "" else AppState.dashboardViewModel.gaugeLabel(field, compact = true),
                        field.unit,
                        shownValue(field, values[field.id]),
                        field.gaugeMin,
                        field.gaugeMax,
                        field.gaugeStartAngleDeg,
                        peaks[field.id],
                        field.warningThreshold,
                        field.criticalThreshold,
                        field.decimals,
                        field.id in staleFields,
                        markers.shortPeak(field.id, now),
                        markers.limitHit(field.id, now),
                        field.gaugeMajorTickInterval,
                        field.gaugeMinorTickInterval,
                        // A dash until it has been read, rather than the dial's resting value.
                        available = field.id in values,
                        vacuumMajorTickInterval = field.gaugeVacuumMajorTickInterval,
                        labelDivisor = field.gaugeLabelDivisor,
                        valueText = { com.suzukiscope.ui.valueText(field, it) },
                        coldThreshold = field.coldThreshold.takeIf { field.id in values },
                    ),
                    GridItem.IMAGE_TYPE_LARGE,
                )
                .setOnClickListener {
                    val graphId = if (field.isGForceMeter) GForceFieldIds.LATERAL else field.id
                    showGraph(if (graphFieldId == graphId) null else graphId)
                }
                .build()
        }
        val gridLimit = runCatching {
            carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID)
        }.getOrDefault(fields.size)
        val padded = centredSlots(fields.size, HOST_COLUMNS)
        // Never let padding push real gauges past the host's item limit.
        val slots = if (padded.size <= gridLimit) padded else fields.indices.toList()
        for (slot in slots) {
            itemListBuilder.addItem(
                if (slot == null) GridItem.Builder().setImage(GaugeIcon.blankIcon(), GridItem.IMAGE_TYPE_LARGE).build() else gaugeItems[slot],
            )
        }

        val recordIcon = if (isLogging) GaugeIcon.recordingFlashIcon(flashOn) else GaugeIcon.loggingStatusIcon(false)
        val onRecord = OnClickListener {
            if (isLogging) AppState.dashboardViewModel.stopLogging() else AppState.dashboardViewModel.startLogging()
            invalidate()
        }
        val onConnect = OnClickListener { AppState.launchAction { AppState.toggleConnection() } }
        val status = AppState.connectionStatus.value

        if (carContext.carAppApiLevel >= 7) {
            // The host allows at most two floating buttons (ACTIONS_CONSTRAINTS_FAB); expanding to four threw
            // and showed "dashboard failed". So the dashboard keeps one "…" button that opens the actions screen.
            val fabs = listOf(
                Action.Builder()
                    .setIcon(GaugeIcon.moreActionsIcon(false))
                    .setBackgroundColor(if (isLogging && flashOn) CarColor.RED else connectionColor(AppState.indicator.value))
                    .setOnClickListener {
                        carContext.getCarService(ScreenManager::class.java).push(ActionsCarScreen(carContext))
                    }
                    .build(),
            )

            // The plain grid's largest tile leaves most of the screen empty with only a few gauges;
            // the sectioned grid (Car API 8) offers an extra-large tile size.
            if (carContext.carAppApiLevel >= 8 && fields.isNotEmpty()) {
                fields.firstOrNull { it.id == graphFieldId }?.let { field ->
                    return graphTemplate(field, timestampedHistory[field.id].orEmpty(), now)
                }
                // Rows and tile sizes come from the Config tab; each row is its own section, padded to its full width.
                val builder = SectionedItemTemplate.Builder()
                    .setScrollStatePersistenceStrategy(SectionedItemTemplate.SCROLL_STATE_PRESERVE_INDEX)
                // Without chips, a text row is the small title line of the gauge row below it: one full-width
                // line with every entry ("Fuel: 40% · Speed: 0 km/h · …"), the thinnest text the host draws.
                var pendingTitle: String? = null
                for (row in autoLayout.arrange(fields.map { Placement(it.autoRow, it.autoSlot) })) {
                    if (row.size == TileSize.TEXT) {
                        pendingTitle?.let { builder.addSection(textLineSection(it)) }
                        pendingTitle = null
                        val rowFields = row.slots.filterNotNull().map { fields[it] }
                        val chips = textChipSection(rowFields, values)
                        if (chips != null) builder.addSection(chips) else pendingTitle = textLine(rowFields, values)
                        continue
                    }
                    val title = pendingTitle
                    pendingTitle = null
                    builder.addSection(
                        GridSection.Builder()
                            .apply { if (title != null) setTitle(title) }
                            .setItemSize(row.size.gridItemSize())
                            .setItemImageShape(GridSection.ITEM_IMAGE_SHAPE_CIRCLE)
                            .setItems(row.slots.map { slot -> if (slot == null) blankItem() else gaugeItems[slot] })
                            .build(),
                    )
                }
                // A text row with no gauge row below it keeps its own line.
                pendingTitle?.let { builder.addSection(textLineSection(it)) }
                fabs.forEach { builder.addAction(it) }
                return builder.build()
            }

            // No title/header action/action strip hides the host's header bar entirely; the two
            // controls float over the grid instead, giving the gauges the full screen height.
            return GridTemplate.Builder()
                .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
                .apply {
                    if (carContext.carAppApiLevel >= 8) {
                        setItemImageShape(if (graphFieldId == null) GridTemplate.ITEM_IMAGE_SHAPE_CIRCLE else GridTemplate.ITEM_IMAGE_SHAPE_UNSET)
                    }
                }
                .setSingleList(itemListBuilder.build())
                .apply {
                    if (graphFieldId != null) addAction(graphBackAction()) else fabs.forEach { addAction(it) }
                }
                .build()
        }

        val actionStrip = ActionStrip.Builder()
            .addAction(Action.Builder().setIcon(recordIcon).setOnClickListener(onRecord).build())
            .addAction(Action.Builder().setIcon(connectionIcon).setOnClickListener(onConnect).build())
            .build()

        return GridTemplate.Builder()
            .setTitle(compactStatus(status, AppState.indicator.value, isLogging))
            .setHeaderAction(Action.APP_ICON)
            .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
            .setItemImageShape(GridTemplate.ITEM_IMAGE_SHAPE_CIRCLE)
            .setSingleList(itemListBuilder.build())
            .setActionStrip(actionStrip)
            .build()
    }

    // Set once chips fail to build on this head unit; the text row then uses a title line.
    private var textChipsFailed = false

    private val heldWidths = com.suzukiscope.ui.HeldChipWidths()

    private fun textEntries(
        rowFields: List<com.suzukiscope.core.field.FieldDefinition>,
        values: Map<String, Double>,
    ): List<Pair<com.suzukiscope.core.field.FieldDefinition, String>> {
        // The car's font gives digits different widths, so swap in the monospaced ones (U+1D7F6 up).
        fun String.evenDigits() = buildString {
            for (c in this@evenDigits) if (c in '0'..'9') appendCodePoint(0x1D7F6 + (c - '0')) else append(c)
        }
        return rowFields.map { field ->
            // Raw value, so a field with no reading shows a dash rather than a gauge's resting value.
            val plain = com.suzukiscope.ui.chipText(field, values[field.id], available = field.derivedMetric == null || field.id in values)
            val text = plain.evenDigits()
            field to when {
                // The blanks are part of the clock's own item, so the car draws no extra separator around them.
                field.isClock -> "\u00A0".repeat(field.spaceBefore) + text
                // Nothing to hold still without a reading, and padding the dashes would push the last items off the row.
                values[field.id] == null -> text
                // Kept at its widest (in digit-wide blanks), so a changing number doesn't move the other items. The blanks
                // go before the value: after it, the car's dot would drift away from a short reading.
                // Counted in characters as seen: each monospaced digit is two chars to Kotlin.
                else -> {
                    val blanks = "\u2007".repeat(heldWidths.hold(field, plain).length - text.codePointCount(0, text.length))
                    val valueAt = text.indexOf(": ") + 2
                    text.substring(0, valueAt) + blanks + text.substring(valueAt)
                }
            }
        }
    }

    /** "Fuel: 40% · Speed: 0 km/h · …" for hosts without chips. */
    private fun textLine(rowFields: List<com.suzukiscope.core.field.FieldDefinition>, values: Map<String, Double>): String =
        textEntries(rowFields, values).joinToString("  \u00B7  ") { it.second }

    private fun textLineSection(text: String): androidx.car.app.model.Section<*> =
        androidx.car.app.model.RowSection.Builder()
            .addItem(androidx.car.app.model.Row.Builder().setTitle(text).build())
            .build()

    /**
     * The text row as one chip per field ("Gear: 5"), sized by the host to their text. Chips need Car API 9
     * and are experimental in this car-app version; returns null on older hosts or if a chip fails to build,
     * and the row then becomes the title line of the gauge row below.
     */
    @androidx.annotation.OptIn(androidx.car.app.annotations.ExperimentalCarApi::class)
    private fun textChipSection(
        rowFields: List<com.suzukiscope.core.field.FieldDefinition>,
        values: Map<String, Double>,
    ): androidx.car.app.model.Section<*>? {
        if (textChipsFailed || carContext.carAppApiLevel < 9) return null
        return try {
            androidx.car.app.model.ChipSection.Builder()
                .setItems(
                    textEntries(rowFields, values).map { (field, text) ->
                        // Tinted from the field's limits where the host honours text colour spans.
                        val level = com.suzukiscope.ui.limitLevelOf(field, values[field.id], field.derivedMetric == null || field.id in values)
                        val title = android.text.SpannableString(text)
                        when (level) {
                            com.suzukiscope.ui.LimitLevel.CRITICAL -> androidx.car.app.model.CarColor.RED
                            com.suzukiscope.ui.LimitLevel.WARNING -> androidx.car.app.model.CarColor.YELLOW
                            com.suzukiscope.ui.LimitLevel.COLD -> androidx.car.app.model.CarColor.BLUE
                            null -> null
                        }?.let {
                            title.setSpan(androidx.car.app.model.ForegroundCarColorSpan.create(it), 0, text.length, android.text.Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                        }
                        androidx.car.app.model.Chip.Builder()
                            .setTitle(title)
                            .setOnClickListener { showGraph(if (graphFieldId == field.id) null else field.id) }
                            .build()
                    },
                )
                .build()
        } catch (e: Exception) {
            textChipsFailed = true
            com.suzukiscope.android.AutoCrashLog.append("Android Auto text-row chips failed; using a title line", e)
            null
        }
    }

    private fun blankItem(): GridItem = GridItem.Builder().setImage(GaugeIcon.blankIcon(), GridItem.IMAGE_TYPE_LARGE).build()

    private fun TileSize.gridItemSize() = when (this) {
        TileSize.EXTRA_LARGE -> GridSection.ITEM_SIZE_EXTRA_LARGE
        TileSize.LARGE -> GridSection.ITEM_SIZE_LARGE
        TileSize.TEXT -> GridSection.ITEM_SIZE_SMALL
    }

    private fun showGraph(fieldId: String?) {
        // The clock has nothing to graph.
        if (fieldId != null && AppState.dashboardViewModel.registry.get(fieldId)?.isAppItem == true) return
        graphFieldId = fieldId
        graphBackCallback.isEnabled = fieldId != null
        invalidate()
    }

    private fun graphBackAction(): Action = Action.Builder()
        .setIcon(CarIcon.BACK)
        .setBackgroundColor(CarColor.SECONDARY)
        .setOnClickListener { showGraph(null) }
        .build()

    // Templates can't draw full screen for this app category, so one large graph is sliced across the dashboard's rows of tiles.
    private fun graphTemplate(
        field: com.suzukiscope.core.field.FieldDefinition,
        points: List<com.suzukiscope.core.log.Reading>,
        now: Long,
    ): Template {
        // The line drawn for the power and torque gauge is its power.
        val title = if (field.id == com.suzukiscope.core.session.PowerTorqueGauge.ID) "Power" else AppState.dashboardViewModel.gaugeLabel(field)
        val tiles = GaugeHistoryIcon.renderTiles(title, points, field.unit, now, field.gaugeMin, field.gaugeMax, field.decimals)
        val close = OnClickListener { showGraph(null) }
        val builder = SectionedItemTemplate.Builder().addAction(graphBackAction())
        tiles.forEach { row ->
            builder.addSection(
                GridSection.Builder()
                    .setItemSize(GridSection.ITEM_SIZE_LARGE)
                    .setItemImageShape(GridSection.ITEM_IMAGE_SHAPE_UNSET)
                    .setItems(row.map { GridItem.Builder().setImage(it, GridItem.IMAGE_TYPE_LARGE).setOnClickListener(close).build() })
                    .build(),
            )
        }
        return builder.build()
    }

    private val shownValues = HashMap<String, Double>()

    // Adaptive smoothing: jitter within a small band is averaged, larger moves are shown at once so real inputs don't lag.
    private fun shownValue(field: com.suzukiscope.core.field.FieldDefinition, raw: Double?): Double {
        if (raw == null) {
            shownValues.remove(field.id)
            return field.restValue
        }
        val previous = shownValues[field.id]
        val band = (field.gaugeMax - field.gaugeMin) * JITTER_FRACTION
        val shown = if (previous == null || kotlin.math.abs(raw - previous) > band) raw else previous + (raw - previous) * JITTER_BLEND
        shownValues[field.id] = shown
        return shown
    }

    /** With no header there's no status text, so the connect button's colour carries the state. */
    private fun connectionColor(indicator: com.suzukiscope.ui.ConnectionIndicator): CarColor = when (indicator.phase) {
        com.suzukiscope.ui.ConnectionPhase.CONNECTING, com.suzukiscope.ui.ConnectionPhase.WAITING -> CarColor.YELLOW
        com.suzukiscope.ui.ConnectionPhase.CONNECTED ->
            if (indicator.kind == com.suzukiscope.ui.ConnectionKind.TEST_DATA) CarColor.SECONDARY else CarColor.GREEN
        com.suzukiscope.ui.ConnectionPhase.ERROR -> CarColor.RED
        com.suzukiscope.ui.ConnectionPhase.IDLE -> CarColor.SECONDARY
    }

    /** Car template titles are host-styled (large, fixed size) so the only lever we have to make
     * the heading less dominant is keeping its text as short as possible — connection and
     * logging state share this one line since detailed config/logging management lives on the
     * phone, not on this screen. */
    private fun compactStatus(status: String, indicator: com.suzukiscope.ui.ConnectionIndicator, isLogging: Boolean): String {
        val base = when {
            indicator.phase == com.suzukiscope.ui.ConnectionPhase.CONNECTING -> "Connecting\u2026"
            indicator.phase == com.suzukiscope.ui.ConnectionPhase.CONNECTED && indicator.kind == com.suzukiscope.ui.ConnectionKind.BLUETOOTH -> indicator.label.take(20)
            status.startsWith("Connected: Wi-Fi") -> "Wi-Fi"
            status.startsWith("Connected:") -> "Connected"
            status.startsWith("Waiting for Wi-Fi") -> "Waiting for Wi-Fi"
            status.contains("Connecting", ignoreCase = true) || status.contains("initialising", ignoreCase = true) -> "Connecting\u2026"
            status.contains("Simulated", ignoreCase = true) -> "Test data"
            status.contains("Disconnected", ignoreCase = true) -> "Disconnected"
            status.contains("failed", ignoreCase = true) || status.contains("lost", ignoreCase = true) || status.contains("error", ignoreCase = true) -> "Connection error"
            else -> status.take(20)
        }
        return if (isLogging) "$base \u00b7 REC" else base
    }
}
