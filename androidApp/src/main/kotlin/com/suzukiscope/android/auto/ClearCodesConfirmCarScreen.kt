package com.suzukiscope.android.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import com.suzukiscope.android.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * AA confirmation before clearing engine codes, opened from the actions screen. Always saves a snapshot first, like the
 * phone's dialog does by default. The clear runs in the app's own scope, as a screen's work is cancelled when it closes;
 * the result is shown here, or as a toast if the driver has already gone back.
 */
class ClearCodesConfirmCarScreen(carContext: CarContext) : Screen(carContext) {
    private var working = false
    private var outcome: String? = null

    override fun onGetTemplate(): Template {
        val screenManager = carContext.getCarService(ScreenManager::class.java)
        if (working) {
            return MessageTemplate.Builder("Saving a snapshot, then clearing").setTitle("Clearing engine codes").setHeaderAction(Action.BACK).setLoading(true).build()
        }
        outcome?.let { result ->
            return MessageTemplate.Builder(result)
                .setTitle("Engine codes")
                .setHeaderAction(Action.BACK)
                .addAction(Action.Builder().setTitle("Done").setOnClickListener { screenManager.pop() }.build())
                .build()
        }
        // The car shows about two lines of this, so it's kept short.
        return MessageTemplate.Builder(
            "Saves an ECU snapshot first. Also erases freeze-frame data and resets the readiness monitors.",
        )
            .setTitle("Clear engine codes?")
            .setHeaderAction(Action.BACK)
            .addAction(Action.Builder().setTitle("Clear codes").setOnClickListener(::clear).build())
            .addAction(Action.Builder().setTitle("Cancel").setOnClickListener { screenManager.pop() }.build())
            .build()
    }

    private fun clear() {
        if (working) return
        working = true
        invalidate()
        AppState.launchAction {
            val dashboard = AppState.dashboardViewModel
            val result = if (dashboard.isUsingHardwareSource()) {
                AppState.dtcViewModel.clearEngine(dashboard.connectedVin, dashboard.odometerKm.value)
            } else {
                "Not cleared: connect to the car first"
            }
            withContext(Dispatchers.Main) {
                working = false
                outcome = result
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) invalidate()
                else runCatching { CarToast.makeText(carContext, result, CarToast.LENGTH_LONG).show() }
            }
        }
    }
}
