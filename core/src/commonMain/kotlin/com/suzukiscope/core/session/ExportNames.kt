package com.suzukiscope.core.session

/**
 * The name of a generated log, snapshot or CSV: `<prefix>-<car>-<stamp><extension>`. The car tag is the last six
 * characters of the VIN, which is the same on every phone; without a VIN (test data, a failed connection) it is left out.
 */
fun carFileName(prefix: String, vin: String?, stamp: String, extension: String): String =
    listOfNotNull(prefix, vin?.trim()?.takeIf { it.length == 17 }?.takeLast(6)?.uppercase(), stamp)
        .joinToString("-") + extension

/** The tag [carFileName] adds sits right before a date-time or millisecond stamp. */
private val CAR_TAG = Regex("-([A-Z0-9]{6})-(?:\\d{8}-\\d{6}|\\d{13})")

/** The folder a generated file is saved under, one per car: its name's VIN tag, or "No VIN" without one. */
fun carFolderName(fileName: String): String = CAR_TAG.find(fileName)?.groupValues?.get(1) ?: "No VIN"
