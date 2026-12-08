package com.suzukiscope.core.session

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Filesystem-safe, human-readable session identifier for naming per-session export files. */
fun newSessionId(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

/** Local date and time for exported lists, e.g. "2026-12-08 07:15". */
fun formatDateTime(timeMs: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timeMs))
