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
