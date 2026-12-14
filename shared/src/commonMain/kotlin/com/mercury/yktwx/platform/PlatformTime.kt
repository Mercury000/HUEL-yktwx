package com.mercury.yktwx.platform

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atTime
import kotlinx.datetime.number
import kotlinx.datetime.onDay
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

val ShanghaiTimeZone: TimeZone = TimeZone.of("Asia/Shanghai")

fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()

fun currentInstant(): Instant = Clock.System.now()

expect fun monotonicMillis(): Long

internal expect fun uptimeMillis(): Long

internal expect fun formatLocalDateMinute(millis: Long): String

internal fun formatMinutesSeconds(seconds: Long): String =
    (seconds / 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0')

fun currentLocalDate(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    Clock.System.now().toLocalDateTime(zone).date

fun currentLocalDateTime(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDateTime =
    Clock.System.now().toLocalDateTime(zone)

fun LocalDateTime.formatCompactTimestamp(): String = buildString(14) {
    append(year.toString().padStart(4, '0'))
    append(month.number.toString().padStart(2, '0'))
    append(day.toString().padStart(2, '0'))
    append(hour.toString().padStart(2, '0'))
    append(minute.toString().padStart(2, '0'))
    append(second.toString().padStart(2, '0'))
}

fun parseStrictDateTime(value: String): LocalDateTime {
    require(value.length == 19 && value[10] == ' ')
    return LocalDateTime.parse(value.replace(' ', 'T'))
}

private val serviceTimestamp = Regex("([0-9]{4}|\\+[0-9]{5,9})-([0-9]{2})-([0-9]{2}) ([0-9]{2}):([0-9]{2}):([0-9]{2})")

internal fun parseServiceDateTime(value: String): LocalDateTime {
    val (year, month, day, hour, minute, second) = requireNotNull(serviceTimestamp.matchEntire(value)).destructured
    val period = YearMonth(year.toInt(), month.toInt())
    require(period.year > 0 && day.toInt() in 1..31)
    val date = period.onDay(minOf(day.toInt(), period.numberOfDays))
    if (hour == "24" && minute == "00" && second == "00") return date.plus(DatePeriod(days = 1)).atTime(0, 0)
    return date.atTime(hour.toInt(), minute.toInt(), second.toInt())
}

fun parseShanghaiDateTimeMillis(value: String): Long? =
    runCatching { parseServiceDateTime(value).toInstant(ShanghaiTimeZone).toEpochMilliseconds() }.getOrNull()

fun nextDay3AmShanghaiMillis(epochMillis: Long): Long {
    val date = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(ShanghaiTimeZone).date
    return date.plus(DatePeriod(days = 1)).atTime(3, 0).toInstant(ShanghaiTimeZone).toEpochMilliseconds()
}

data class YearMonthValue(val year: Int, val month: Int) : Comparable<YearMonthValue> {
    private val period = YearMonth(year, month)

    fun atDay(day: Int): LocalDate = period.onDay(day)

    fun lengthOfMonth(): Int = period.numberOfDays

    fun atEndOfMonth(): LocalDate = period.lastDay

    fun plusMonths(delta: Long): YearMonthValue = from(period.plus(delta, DateTimeUnit.MONTH).firstDay)

    fun minusMonths(delta: Long): YearMonthValue = plusMonths(-delta)

    override fun compareTo(other: YearMonthValue): Int = period.compareTo(other.period)

    override fun toString(): String = period.toString()

    companion object {
        fun from(date: LocalDate): YearMonthValue = YearMonthValue(date.year, date.month.number)

        fun now(zone: TimeZone = TimeZone.currentSystemDefault()): YearMonthValue = from(currentLocalDate(zone))

        fun parse(text: String): YearMonthValue = from(YearMonth.parse(text).firstDay)
    }
}
