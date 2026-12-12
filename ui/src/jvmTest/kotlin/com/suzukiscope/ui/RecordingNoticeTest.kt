package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.session.SimulatedLiveDataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RecordingNoticeTest {
    @Test
    fun recordingWithNothingConnectedSaysSo() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val viewModel = DashboardViewModel(scope, SimulatedLiveDataSource(), FieldRegistry.withExampleDefaults())
        val said = ArrayList<String>()
        scope.launch(start = CoroutineStart.UNDISPATCHED) { viewModel.recordingNotices.collect { said += it } }
        viewModel.startLogging()
        viewModel.stopLogging()
        assertEquals(listOf("Not connected: recording starts once readings come in", "Nothing was recorded"), said)
        // Test data isn't a car, so nothing may be sent or cleared.
        assertFalse(viewModel.hardwareConnected.value)
        scope.cancel()
    }
}
