package com.mercury.yktwx.platform

import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun monotonicMillis(): Long = SystemClock.elapsedRealtime()

internal actual fun uptimeMillis(): Long = SystemClock.uptimeMillis()

internal actual fun formatLocalDateMinute(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(millis))
