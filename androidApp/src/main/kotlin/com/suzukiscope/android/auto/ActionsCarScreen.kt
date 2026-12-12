package com.suzukiscope.android.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.suzukiscope.android.AppState
import com.suzukiscope.android.R
import com.suzukiscope.ui.ConnectionKind
import com.suzukiscope.ui.ConnectionPhase
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Opened from the dashboard's single "…" button: Clear codes, Layout, Record and Connect as large tiles,
 * on the right of the row (the driver's side in this right-hand-drive car).
 * The car host allows only two floating buttons on the dashboard, so the actions live here. One tap does
 * the action and returns to the dashboard (Clear codes goes on to its confirmation screen).
 */
class ActionsCarScreen(carContext: CarContext) : Screen(carContext) {
    private var watcher: Job? = null

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // Keeps the Connect tile's wording (Connect / Cancel / Disconnect) current while open.
                watcher = lifecycleScope.launch { AppState.indicator.collect { invalidate() } }
            }

            override fun onStop(owner: LifecycleOwner) {
                watcher?.cancel()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val screenManager = carContext.getCarService(ScreenManager::class.java)
        val indicator = AppState.indicator.value
        val isLogging = AppState.dashboardViewModel.isLogging.value
        val connectTitle = when {
            indicator.phase == ConnectionPhase.CONNECTING -> "Cancel connect"
            indicator.phase == ConnectionPhase.CONNECTED && indicator.kind != ConnectionKind.TEST_DATA -> "Disconnect"
            indicator.phase == ConnectionPhase.WAITING -> "Stop waiting"
            else -> "Connect"
        }
        // Vector icons stay sharp at the large tile size; the tint shows the state at a glance.
        val connectTint = when (indicator.phase) {
            ConnectionPhase.CONNECTED -> CarColor.GREEN
            ConnectionPhase.CONNECTING, ConnectionPhase.WAITING -> CarColor.YELLOW
            ConnectionPhase.ERROR -> CarColor.RED
            ConnectionPhase.IDLE -> null
        }
        val connectIcon = icon(
            when {
                AppState.usesTestData() -> R.drawable.ic_test_data
                AppState.usesBluetooth() -> R.drawable.ic_bluetooth
                else -> R.drawable.ic_wifi
            },
            connectTint,
        )
        val recordIcon = if (isLogging) icon(R.drawable.ic_stop, CarColor.RED) else icon(R.drawable.ic_recording, CarColor.RED)
        // Only worth a tile with more than one layout; a tap moves to the next and goes back to the dials.
        val layouts = AppState.dashboardViewModel.savedLayouts.value
        val layoutNames = layouts.names
        val nextLayout = layoutNames.takeIf { it.size > 1 }?.let { it[(it.indexOf(layouts.active) + 1) % it.size] }
        val canClear = AppState.dashboardViewModel.hardwareConnected.value
        val items = ItemList.Builder()
            // Right-hand drive: blank tiles first push the actions to the driver's side of the row, and the most used
            // sit furthest right, nearest the driver.
            .apply {
                repeat(HOST_COLUMNS - if (nextLayout != null) 4 else 3) {
                    addItem(GridItem.Builder().setImage(GaugeIcon.blankIcon(), GridItem.IMAGE_TYPE_LARGE).build())
                }
            }
            .addItem(
                GridItem.Builder()
                    .setTitle("Clear codes")
                    .apply { if (!canClear) setText("Offline") }
                    .setImage(if (canClear) icon(R.drawable.ic_clear_codes, null) else greyIcon(R.drawable.ic_clear_codes), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        if (canClear) {
                            screenManager.pop()
                            screenManager.push(ClearCodesConfirmCarScreen(carContext))
                        } else {
                            CarToast.makeText(carContext, "Connect to the car first", CarToast.LENGTH_LONG).show()
                        }
                    }
                    .build(),
            )
            .apply {
                nextLayout?.let { next ->
                    addItem(
                        GridItem.Builder()
                            .setTitle("Layout")
                            .setText(layouts.active)
                            .setImage(icon(R.drawable.ic_layout, null), GridItem.IMAGE_TYPE_LARGE)
                            .setOnClickListener {
                                AppState.dashboardViewModel.selectLayout(next)
                                screenManager.pop()
                            }
                            .build(),
                    )
                }
            }
            .addItem(
                GridItem.Builder()
                    .setTitle(if (isLogging) "Stop" else "Record")
                    .apply { if (isLogging) setText("Recording") }
                    .setImage(recordIcon, GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        if (isLogging) AppState.dashboardViewModel.stopLogging() else AppState.dashboardViewModel.startLogging()
                        screenManager.pop()
                    }
                    .build(),
            )
            .addItem(
                GridItem.Builder()
                    .setTitle(connectTitle)
                    // After test data, Connect here goes back to the car's adapter, so it isn't labelled as test data.
                    .apply { if (indicator.kind != ConnectionKind.TEST_DATA || AppState.usesTestData()) setText(indicator.label) }
                    .setImage(connectIcon, GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        AppState.launchAction { AppState.toggleConnection() }
                        screenManager.pop()
                    }
                    .build(),
            )
            .build()
        @Suppress("DEPRECATION")
        return GridTemplate.Builder()
            .setTitle("Actions")
            .setHeaderAction(Action.BACK)
            .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
            .setSingleList(items)
            .build()
    }

    /** For a tile that can't be used right now. Drawn grey, as the car brightens a dark tint until it looks usable. */
    private fun greyIcon(res: Int): CarIcon {
        val drawable = androidx.core.content.ContextCompat.getDrawable(carContext, res)!!.mutate()
        drawable.setTint(0xFF616161.toInt())
        val bitmap = android.graphics.Bitmap.createBitmap(240, 240, android.graphics.Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(android.graphics.Canvas(bitmap))
        return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
    }

    private fun icon(res: Int, tint: CarColor?): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, res)).apply { tint?.let { setTint(it) } }.build()
}
