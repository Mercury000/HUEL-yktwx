package com.mercury.yktwx

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.ui.pages.ReferenceProjectCache
import com.mercury.yktwx.ui.pages.referenceCatalogJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReferenceProjectsTest {
    @Test fun metadataSummaryUsesAvailableLicenseDeveloperOrOrganization() = runBlocking {
        val catalog = ReferenceProjectCache().load {
            """
            {
              "libraries": [
                {"uniqueId":"both","name":"Both","website":"https://example.com/both",
                 "developers":[{"name":"Alice"},{"name":"Bob"}],"organization":{"name":"Team"},"licenses":["MIT"]},
                {"uniqueId":"developer","name":"Developer","website":"https://example.com/developer",
                 "developers":[{"name":"Alice"}],"licenses":[]},
                {"uniqueId":"license","name":"License","website":"https://example.com/license",
                 "developers":[],"licenses":["MIT"]},
                {"uniqueId":"neither","name":"Neither","website":"https://example.com/neither",
                 "developers":[{"name":" "}],"organization":{"name":" "},"licenses":[]},
                {"uniqueId":"organization","name":"Organization","website":"https://example.com/organization",
                 "developers":[{"name":" "}],"organization":{"name":"Team"},"licenses":["MIT"]}
              ],
              "licenses": {"MIT":{"name":"MIT","url":"https://opensource.org/licenses/MIT"}}
            }
            """.trimIndent()
        }
        assertEquals(
            mapOf(
                "Both" to "MIT | Alice, Bob",
                "Developer" to "Alice",
                "License" to "MIT",
                "Neither" to null,
                "Organization" to "MIT | Team",
            ),
            catalog.associate { it.name to it.summary },
        )
    }

    @Test fun failedReadCanRetryAndOnlySuccessfulCatalogIsCached() = runBlocking {
        val cache = ReferenceProjectCache()
        assertTrue(cache.load { throw IOException() }.isEmpty())
        assertNull(cache.current)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val catalog = cache.load { referenceCatalogJson(PlatformContext(app)) }
        assertTrue(catalog.isNotEmpty())
        assertEquals(catalog.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }), catalog)
        assertSame(catalog, cache.load { error("Already cached") })
    }

    @Test fun cancellationAndErrorsPropagateWithoutCaching() {
        val cache = ReferenceProjectCache()
        assertThrows(CancellationException::class.java) { runBlocking { cache.load { throw CancellationException() } } }
        assertThrows(AssertionError::class.java) { runBlocking { cache.load { throw AssertionError() } } }
        assertNull(cache.current)
    }
}
