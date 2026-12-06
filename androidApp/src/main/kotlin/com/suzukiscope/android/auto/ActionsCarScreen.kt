package com.suzukiscope.android.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.Action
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
import com.suzukiscope.ui.ConnectionKind
import com.suzukiscope.ui.ConnectionPhase
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Opened from the dashboard's single "…" button: Connect, Record and Clear codes as three large tiles.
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
        val connectIcon = when {
            AppState.usesTestData() -> GaugeIcon.testDataIcon()
            AppState.usesBluetooth() -> CarIcon.Builder(IconCompat.createWithResource(carContext, com.suzukiscope.android.R.drawable.ic_bluetooth)).build()
            else -> GaugeIcon.connectionStatusIcon(AppState.dashboardViewModel.isUsingHardwareSource())
        }
        val items = ItemList.Builder()
            .addItem(
                GridItem.Builder()
                    .setTitle(connectTitle)
                    .setText(indicator.label)
                    .setImage(connectIcon, GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        AppState.launchAction { AppState.toggleConnection() }
                        screenManager.pop()
                    }
                    .build(),
            )
            .addItem(
                GridItem.Builder()
                    .setTitle(if (isLogging) "Stop recording" else "Record")
                    .setImage(GaugeIcon.loggingStatusIcon(isLogging), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        if (isLogging) AppState.dashboardViewModel.stopLogging() else AppState.dashboardViewModel.startLogging()
                        screenManager.pop()
                    }
                    .build(),
            )
            .addItem(
                GridItem.Builder()
                    .setTitle("Clear codes")
                    .setImage(GaugeIcon.clearCodesIcon(), GridItem.IMAGE_TYPE_LARGE)
                    .setOnClickListener {
                        screenManager.pop()
                        screenManager.push(ClearCodesConfirmCarScreen(carContext))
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
}
