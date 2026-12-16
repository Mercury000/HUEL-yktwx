package com.mercury.yktwx

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentReturnObserverTest {
    @Test
    fun rejectionIsDeliveredOnceForTheLiveLaunchOnly() = runTest {
        var failures = 0
        var checks = 0
        val observer = PaymentReturnObserver(this, { null }, { false }) { checks++ }
        observer.foreground()
        observer.resumed(true)
        val old = observer.launched { failures++ }
        observer.reset()
        val current = observer.launched { failures++ }
        old(false)
        assertEquals(0, failures)
        current(false)
        current(false)
        assertEquals(1, failures)
        observer.paused()
        observer.resumed(true)
        testScheduler.runCurrent()
        assertEquals(0, checks)
    }

    @Test
    fun returnStartsOneCheckAndIgnoresLateFailure() = runTest {
        var checks = 0
        val observer = PaymentReturnObserver(this, { null }, { false }) { checks++ }
        observer.foreground()
        observer.resumed(true)
        val complete = observer.launched { error("Consumed launch received a late failure") }
        observer.paused()
        complete(true)
        complete(false)
        observer.resumed(true)
        testScheduler.runCurrent()
        assertEquals(1, checks)
        observer.consume()
        complete(false)
    }
}
