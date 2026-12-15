package com.mercury.yktwx

import com.mercury.yktwx.platform.YearMonthValue
import com.mercury.yktwx.platform.formatMinutesSeconds
import com.mercury.yktwx.platform.parseShanghaiDateTimeMillis
import com.mercury.yktwx.platform.parseStrictDateTime
import com.mercury.yktwx.ui.pages.hellobikeCardExpiry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class PlatformTimeTest {
    @Test fun deviceTimersDoNotNarrowMinutesToInt() {
        for (seconds in listOf(0L, 1L, 59L, 60L, 3600L, 6001L, (Int.MAX_VALUE + 1L) * 60, Long.MAX_VALUE)) {
            assertEquals(String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60), formatMinutesSeconds(seconds))
        }
    }

    @Test fun bikeCardExpiryUsesTheDeviceZoneAndKeepsTheOriginalSecondBounds() {
        val original = TimeZone.getDefault()
        try {
            for (zone in listOf("Asia/Shanghai", "America/Los_Angeles", "Asia/Kathmandu")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
                for (seconds in listOf(null, -1L, 0L, 1L, 1_719_792_000L, 1_735_689_600L, Long.MAX_VALUE / 1000, Long.MAX_VALUE)) {
                    val expected = seconds?.takeIf { it > 0 && it <= Long.MAX_VALUE / 1000 }?.let { formatter.format(Date(it * 1000)) }
                    assertEquals("$zone $seconds", expected, hellobikeCardExpiry(seconds))
                }
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test fun serviceAndFeeTimestampsKeepTheirOriginalResolverStyles() {
        val service = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val fee = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
        val shanghai = ZoneId.of("Asia/Shanghai")
        for (raw in listOf("2024-02-29 12:00:01", "2025-02-29 23:59:59", "2024-02-31 00:00:00",
            "2026-12-31 24:00:00", "2026-01-01 24:00:01", "2026-04-31 24:00:00", "2026-00-00 00:00:00",
            "2026-04-32 00:00:00", "2026-12-31 23:59:60", "2026-12-31 23:60:00", "0000-01-01 00:00:00",
            " 2026-01-01 12:00:00", "2026-01-01 12:00:00 ", "2026-01-01T12:00:00", "2026-1-1 1:2:3")) {
            val expected = runCatching { LocalDateTime.parse(raw, service).atZone(shanghai).toInstant().toEpochMilli() }.getOrNull()
            assertEquals(raw, expected, parseShanghaiDateTimeMillis(raw))
            assertEquals(raw, runCatching { LocalDateTime.parse(raw, fee).toString() }.getOrNull(),
                runCatching { parseStrictDateTime(raw).toString() }.getOrNull())
        }
    }

    @Test fun billingPeriodsMatchJavaYearMonth() {
        for (raw in listOf("1900-02", "2000-02", "2024-02", "2026-12", "2026-13", "2026-00", "2026-1",
            " 2026-01", "2026-01 ", "2026-+1", "2026-01-01", "0000-01")) {
            val expected = runCatching { YearMonth.parse(raw) }.getOrNull()
            val actual = runCatching { YearMonthValue.parse(raw) }.getOrNull()
            assertEquals(raw, expected?.toString(), actual?.toString())
            assertEquals(raw, expected?.atEndOfMonth()?.toString(), actual?.atEndOfMonth()?.toString())
            assertEquals(raw, expected?.minusMonths(13)?.toString(), actual?.minusMonths(13)?.toString())
        }
    }
}
