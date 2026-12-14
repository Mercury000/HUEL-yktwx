package com.mercury.yktwx.platform

import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlin.time.TimeSource

private val bootMark = TimeSource.Monotonic.markNow()

actual fun monotonicMillis(): Long = bootMark.elapsedNow().inWholeMilliseconds

internal actual fun uptimeMillis(): Long = monotonicMillis()

internal actual fun formatLocalDateMinute(millis: Long): String {
    val date = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${date.year}-${platformFormatInt2(date.month.number)}-${platformFormatInt2(date.day)} ${platformFormatInt2(date.hour)}:${platformFormatInt2(date.minute)}"
}
