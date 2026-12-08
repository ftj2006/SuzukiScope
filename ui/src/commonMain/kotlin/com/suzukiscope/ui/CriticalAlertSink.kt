package com.suzukiscope.ui

/** Platform-specific way to get the driver's attention (vibration, chime and speech on Android). Fires once per
 * threshold crossing, not on every poll. */
fun interface CriticalAlertSink {
    /** [speech] is said aloud after the [chime], if there is one; null means nothing is spoken. */
    fun alert(chime: Boolean, speech: String?)
}
