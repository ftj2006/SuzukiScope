package com.suzukiscope.core.session

/**
 * The odometer as it stands now: the engine ECU's figure (table `21 34`), read at connect and then about once a
 * minute. The ECU's copy moves with the distance driven (it matched the cluster's at every read on a logged drive), so
 * no distance is added between reads. What's shown never goes backwards within a connection.
 */
class OdometerEstimate {
    private var shownKm: Int? = null

    /** The odometer now; null until the ECU has been read this connection. */
    val km: Int? get() = shownKm

    /** A new connection (or another car): start again from the next read. */
    fun reset() {
        shownKm = null
    }

    fun onRead(km: Int) {
        if (km <= 0) return
        shownKm = shownKm?.let { maxOf(it, km) } ?: km
    }
}
