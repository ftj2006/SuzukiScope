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

/** The 8-digit date in a generated file's stamp, as yyyy-MM-dd; null when the name has none (e.g. a millisecond stamp). */
fun fileStampDate(fileName: String): String? =
    Regex("-(\\d{4})(\\d{2})(\\d{2})-\\d{6}").find(fileName)?.destructured?.let { (y, m, d) -> "$y-$m-$d" }

/**
 * Where a generated file belongs under Documents: `SuzukiScope/<car>/<Logs or Debug>/<date>`. CSVs are logs, the rest
 * debug files. The date comes from the name's stamp, else [fallbackDate] (the day it was saved). A name without a car
 * tag goes to [untaggedCar] when given (the phone's main car, for files from before names were tagged), else "No VIN".
 */
fun exportFolder(fileName: String, fallbackDate: String, untaggedCar: String? = null): String {
    val kind = if (fileName.endsWith(".csv")) "Logs" else "Debug"
    val car = carFolderName(fileName).takeIf { it != NO_VIN_FOLDER } ?: untaggedCar ?: NO_VIN_FOLDER
    return "SuzukiScope/$car/$kind/${fileStampDate(fileName) ?: fallbackDate}"
}

const val NO_VIN_FOLDER = "No VIN"

/**
 * A car's tag: the last six characters of its VIN, as in file and folder names. Runs and drives are grouped by it, so
 * ones rebuilt from a log that only names the tag sit with the ones recorded live under the full VIN.
 */
fun carTag(vinOrTag: String): String = vinOrTag.takeLast(6).uppercase()

/**
 * Today's name for a file saved by an older version: without the "pj-" prefix used before 1.6.54, and with [carTag]
 * added before the stamp when the name has no tag (as in `suzukiscope-raw-117221-20261205-161200.txt`). Names already
 * in today's form come back unchanged.
 */
fun modernFileName(fileName: String, carTag: String?): String {
    val name = fileName.removePrefix("pj-")
    if (carTag == null || carFolderName(name) != NO_VIN_FOLDER) return name
    val stamped = Regex("^(.+?)-(\\d{8}-\\d{6}|\\d{13})(\\..+)?$").find(name) ?: return name
    val (base, stamp, ext) = stamped.destructured
    return "$base-$carTag-$stamp$ext"
}
