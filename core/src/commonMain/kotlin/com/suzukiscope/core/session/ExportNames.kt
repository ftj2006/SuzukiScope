package com.suzukiscope.core.session

/**
 * The name of a generated log, snapshot or CSV: `<prefix>-<car>-<stamp><extension>`. The car tag is the last six
 * characters of the VIN, which is the same on every phone; without a VIN (test data, a failed connection) it is left out.
 */
fun carFileName(prefix: String, vin: String?, stamp: String, extension: String): String =
    listOfNotNull(prefix, vin?.trim()?.takeIf { it.length == 17 }?.takeLast(6)?.uppercase(), stamp)
        .joinToString("-") + extension
