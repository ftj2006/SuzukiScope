package com.suzukiscope.android.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import com.suzukiscope.android.AppState
import kotlinx.coroutines.launch

/** AA confirmation before clearing engine codes, pushed from the dashboard's Clear Codes action;
 * mirrors the phone's warning text. Always saves a snapshot first, matching AppScreen's phone dialog. */
class ClearCodesConfirmCarScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val screenManager = carContext.getCarService(ScreenManager::class.java)
        return MessageTemplate.Builder(
            "Clearing also erases freeze-frame data and resets the readiness monitors, which then need a full " +
                "drive cycle before an emissions or roadworthy test will pass. Codes for faults that are still " +
                "present will come back. An ECU snapshot is saved first.",
        )
            .setTitle("Clear engine codes?")
            .setHeaderAction(Action.BACK)
            .addAction(
                Action.Builder()
                    .setTitle("Clear codes")
                    .setOnClickListener {
                        lifecycleScope.launch { AppState.dtcViewModel.clearEngine(snapshotFirst = true) }
                        screenManager.pop()
                    }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setTitle("Cancel")
                    .setOnClickListener { screenManager.pop() }
                    .build(),
            )
            .build()
    }
}
