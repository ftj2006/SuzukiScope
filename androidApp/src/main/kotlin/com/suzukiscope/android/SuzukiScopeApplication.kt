package com.suzukiscope.android

import android.app.Application
import java.io.File

class SuzukiScopeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AutoCrashLog.init(this)
        AppState.initConfigFolds(File(filesDir, "config-folds.txt"))
        AppState.initDebugLogs(File(filesDir, "debug-logs.txt"), File(filesDir, "test-data-option.txt"), File(filesDir, "raw-replies-option.txt"))
        AutoCrashLog.append("Application started")
        // Runs here (not just MainActivity.onCreate) because Android Auto can launch this
        // process directly, without the phone Activity ever starting — field selection/Wi-Fi
        // config/auto-reconnect must be ready before the first car screen is built either way.
        AppState.initPersistence(File(filesDir, "field-config.json"))
        AppState.initVehicleProtocol()
        AppState.initVehicleProfiles(File(filesDir, "vehicle-profiles.json"))
        AppState.initPowerReferences(File(filesDir, "power-references.json"))
        AppState.initAutoLayout(File(filesDir, "auto-layout.json"))
        AppState.initSavedLayouts(File(filesDir, "saved-layouts.json"))
        com.suzukiscope.ui.ClockText.is24Hour = { android.text.format.DateFormat.is24HourFormat(this) }
        AppState.initWifiConfig(File(filesDir, "wifi-config.json"))
        AppState.initLastConnection(File(filesDir, "last-connection.txt"))
        AppState.initLastBluetoothDevice(File(filesDir, "last-bluetooth-device.txt"))
        AppState.initLastHardwareConnection(File(filesDir, "last-hardware-connection.txt"))
        AppState.initScanHistory(File(filesDir, "dtc-scans.json"))
        AppState.initModuleIds(File(filesDir, "module-ids.json"))
        AppState.initDriveLog(File(filesDir, "drives.json"))
        AppState.initPullLog(File(filesDir, "pulls.json"))
        AppState.initDtcModulesPersistence(File(filesDir, "dtc-unresponsive-modules.txt"))
        AppState.initAutoProbe(File(filesDir, "auto-probe-done.txt"))
        AppState.initAlerts(this)
        AppState.startup()
    }
}
