package com.mercury.yktwx

import com.mercury.yktwx.platform.PlatformDecimal
import com.mercury.yktwx.platform.md5
import com.mercury.yktwx.platform.platformFormatMoneyCents
import com.mercury.yktwx.platform.platformFormatYuanExactOrNull
import com.mercury.yktwx.platform.platformParseCentsOrNull
import com.mercury.yktwx.platform.sha256
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

class PlatformNumbersTest {
    private val numbers = listOf("0", "-0.00", "1.2300", "1E+3", "1E-8", ".5", "-.005", "0.0049",
        "-0.0051", "999.995", "-999.995", "92233720368547758.07", "-92233720368547758.08",
        "9223372036854775808", "9007199254740992.01", "9007199254740992.02", "0e+3", "1.2300E+4",
        "+2.", "3.e2", "-.05E-2", "000012.00", "1.500e5", "１２.３", "1000", "5e-35") +
        Random(17).let { random -> List(300) { "${random.nextLong()}.${random.nextInt(100000).toString().padStart(5, '0')}" } }

    @Test fun billAmountsMatchAndroidDisplayAndFilterInput() {
        for (cents in listOf(Long.MIN_VALUE, -12345L, -1L, 0L, 1L, 6496L, 99999999999L, 9007199254740993L, Long.MAX_VALUE)) {
            assertEquals(cents.toString(), String.format(Locale.CHINA, "%.2f", cents / 100.0), platformFormatMoneyCents(cents))
        }
        for (raw in listOf("", " ", ".", ".1", " 12.30 ", "-.005", "0.005", "9.999", "999999999.99")) {
            val expected = raw.trim().toBigDecimalOrNull()?.multiply(BigDecimal(100))?.setScale(0, RoundingMode.HALF_UP)?.toLong()
            assertEquals(raw, expected, platformParseCentsOrNull(raw))
        }
    }

    @Test fun decimalArithmeticFormattingAndRoundingMatchJava() {
        for (raw in numbers) {
            val expected = BigDecimal(raw)
            val actual = PlatformDecimal.parse(raw)
            assertEquals(raw, expected.toPlainString(), actual.toPlainString())
            assertEquals(raw, expected.scale(), actual.scale)
            assertEquals(raw, expected.stripTrailingZeros().scale(), actual.stripTrailingZeros().scale)
            assertEquals(raw, expected.stripTrailingZeros().toPlainString(), actual.stripTrailingZeros().toPlainString())
            for (scale in listOf(-2, 0, 2, 6)) {
                assertEquals("$raw scale=$scale", expected.setScale(scale, RoundingMode.HALF_UP).toPlainString(),
                    actual.setScale(scale).toPlainString())
                assertEquals("$raw exact=$scale", runCatching { expected.setScale(scale, RoundingMode.UNNECESSARY).toPlainString() }.getOrNull(),
                    runCatching { actual.setScale(scale, halfUp = false).toPlainString() }.getOrNull())
            }
            assertEquals(raw, runCatching { expected.movePointRight(2).longValueExact() }.getOrNull(),
                runCatching { actual.toCentsExact() }.getOrNull())
            assertEquals(raw, runCatching { expected.longValueExact() }.getOrNull(), runCatching { actual.toLongExact() }.getOrNull())
            assertEquals(raw, runCatching { expected.intValueExact() }.getOrNull(), runCatching { actual.toIntExact() }.getOrNull())
            val other = BigDecimal("0.0100")
            val sharedOther = PlatformDecimal.parse("0.0100")
            assertEquals(raw, (expected + other).toPlainString(), (actual + sharedOther).toPlainString())
            assertEquals(raw, (expected - other).toPlainString(), (actual - sharedOther).toPlainString())
            assertEquals(raw, expected.compareTo(other).sign, actual.compareTo(sharedOther).sign)
        }
        for (cents in listOf(Long.MIN_VALUE, Long.MAX_VALUE, -1L, 0L, 1L)) {
            assertEquals(BigDecimal.valueOf(cents, 2).toPlainString(), PlatformDecimal.fromCents(cents).toPlainString())
            assertEquals(cents, PlatformDecimal.fromCents(cents).toCentsExact())
        }
        assertTrue(PlatformDecimal.parse("9007199254740992.01") < PlatformDecimal.parse("9007199254740992.02"))
    }

    @Test fun decimalParsingAndEqualityMatchJava() {
        for (raw in listOf("", ".", " 1", "1 ", "-", "+", "-.", "1..2", "NaN", "Infinity", "1e", "1e2e3", "1,000",
            "--1", "1e+", "_1", "1.0E-2147483647", "1E2147483648")) {
            assertNull(raw, PlatformDecimal.parseOrNull(raw))
        }
        for (left in listOf("0", "-0.00", "01.0", "1.00", "1E3", "1000")) {
            for (right in listOf("0.00", "+0", "1.0", "1E+3", "1.0E1", "1000")) {
                val first = PlatformDecimal.parse(left)
                val second = PlatformDecimal.parse(right)
                assertEquals("$left vs $right", BigDecimal(left) == BigDecimal(right), first == second)
                if (first == second) assertEquals(first.hashCode(), second.hashCode())
            }
        }
    }

    @Test fun exactYuanFormattingRejectsInvalidAndRoundedAmounts() {
        assertEquals("0.00", platformFormatYuanExactOrNull("0"))
        assertEquals("3.50", platformFormatYuanExactOrNull("3.500"))
        assertEquals("-1.23", platformFormatYuanExactOrNull("-1.23"))
        assertEquals("92233720368547758.08", platformFormatYuanExactOrNull("92233720368547758.08"))
        assertNull(platformFormatYuanExactOrNull("invalid"))
        assertNull(platformFormatYuanExactOrNull("1.234"))
    }

    @Test fun digestBytesMatchJavaAcrossBlockBoundariesAndUnicode() {
        val payloads = listOf("", "财小通", "abc").map { it.toByteArray() } +
            listOf(55, 56, 63, 64, 65, 127, 128, 4096).map { Random(it).nextBytes(it) }
        for (bytes in payloads) {
            assertArrayEquals(MessageDigest.getInstance("MD5").digest(bytes), md5(bytes))
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(bytes), sha256(bytes))
        }
    }

    private val Int.sign: Int get() = compareTo(0)
}
