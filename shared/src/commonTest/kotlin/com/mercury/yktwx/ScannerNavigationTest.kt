package com.mercury.yktwx

import androidx.lifecycle.SavedStateHandle
import com.mercury.yktwx.ui.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScannerNavigationTest {
    @Test
    fun secondResultCannotPopTheUnderlyingPage() {
        val navigation = AppNavigationViewModel(SavedStateHandle())
        navigation.open(AppRoute.Profile)
        navigation.open(AppRoute.Scanner)
        val attempt = navigation.scannerAttempt
        assertTrue(navigation.finishScanner(attempt))
        assertFalse(navigation.finishScanner(attempt))
        assertEquals(AppRoute.Profile, navigation.backStack.last())
    }

    @Test
    fun cancelledSessionCannotFinishAReopenedScanner() {
        val navigation = AppNavigationViewModel(SavedStateHandle())
        navigation.open(AppRoute.Scanner)
        val cancelled = navigation.scannerAttempt
        navigation.close()
        assertFalse(navigation.finishScanner(cancelled))
        navigation.open(AppRoute.Scanner)
        assertFalse(navigation.finishScanner(cancelled))
        assertTrue(navigation.finishScanner(navigation.scannerAttempt))
        assertEquals(AppRoute.Main, navigation.backStack.last())
    }
}
