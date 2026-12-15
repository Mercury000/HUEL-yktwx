package com.mercury.yktwx

import com.mercury.yktwx.data.appUpdateInstallerFixture
import com.mercury.yktwx.analytics.AnalyticsFixtures
import com.mercury.yktwx.data.HttpFixture
import com.mercury.yktwx.data.fixtureUpdateHttp
import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.mercury.yktwx.data.*
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.analytics.RecordingAnalyticsBackend
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdateViewModelTest {
    @Test fun recreatedDetailsWaitForForegroundAndReopenWithoutDownloadOrExtraCheck() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val store = updateStoreFixture(prefs, "v3")
        store.cacheRelease(update.release)
        fun fresh(saved: SavedStateHandle) = AppUpdateViewModel(store = updateStoreFixture(prefs, "v3"),
            checkUpdate = { count++; update }, installer = AndroidUpdateInstallerClient(appUpdateInstallerFixture(app)), now = { time },
            analytics = AnalyticsFixtures.from(app), savedState = saved).also { models.put("restore-${models.keys().size}", it) }
        val first = fresh(handle)
        first.configure(false, true, true); runCurrent()
        first.checkManually(); runCurrent(); first.presentIfAllowed(true)
        assertTrue(first.state.value.visible)
        val restored = handle.recreated(); models.clear()
        val next = fresh(restored)
        next.configure(false, true, false); runCurrent()
        assertFalse(next.state.value.visible)
        val before = count
        next.configure(false, true, true); runCurrent(); next.presentIfAllowed(true)
        assertTrue(next.state.value.visible)
        assertEquals(4, next.state.value.release?.versionCode)
        assertEquals(before, count)
        assertEquals(UpdateDownloadPhase.Idle, next.state.value.download.phase)
    }

    @Test fun recreatedDetailsFromAnotherChannelDoNotOpenTheOldRelease() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val store = updateStoreFixture(prefs, "v3")
        store.cacheRelease(update.release)
        val first = AppUpdateViewModel(store, { count++; update }, AndroidUpdateInstallerClient(appUpdateInstallerFixture(app)), { time },
            AnalyticsFixtures.from(app), handle).also { models.put("first", it) }
        first.configure(false, true, true); runCurrent()
        first.checkManually(); runCurrent(); first.presentIfAllowed(true)
        val restored = handle.recreated(); models.clear()
        store.repository.update { it.copy(updateChannel = "beta") }
        val next = AppUpdateViewModel(updateStoreFixture(prefs, "v3"), { count++; update }, AndroidUpdateInstallerClient(appUpdateInstallerFixture(app)), { time },
            AnalyticsFixtures.from(app), restored).also { models.put("next", it) }
        next.configure(false, true, true); runCurrent(); next.presentIfAllowed(true)
        assertFalse(next.state.value.visible)
        assertFalse(next.state.value.detailsPending)
        assertEquals(UpdateDownloadPhase.Idle, next.state.value.download.phase)
    }
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = app.getSharedPreferences("update-test", Context.MODE_PRIVATE)
    private val dispatcher = StandardTestDispatcher()
    private val models = ViewModelStore()
    private var time = 1_000_000L
    private var count = 0
    private val events = mutableListOf<UpdateFeedback>()
    private val listeners = CoroutineScope(SupervisorJob() + dispatcher)
    private val update = UpdateCheckResult(UpdateCheckReason.UpdateAvailable,
        UpdateRelease(4, "1.2.0", "修复与优化", "https://cxt.303889.xyz/download/"))
    private fun model(key: String = "v3", check: suspend () -> UpdateCheckResult = { count++; update }) =
        appUpdateViewModelFixture(app, updateStoreFixture(prefs, key), check) { time }
            .also { model ->
                models.put("model-${System.nanoTime()}", model)
                listeners.launch(start = CoroutineStart.UNDISPATCHED) { model.messages.collect { events += it } }
            }
    @Before fun setup() { resetUpdateFixtures(); prefs.edit().clear().commit(); Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { models.clear(); listeners.cancel(); Dispatchers.resetMain(); AnalyticsFixtures.instance = null }

    @Test fun initialPolicyReadinessDoesNotExposeBusinessBeforeForcedPolicyLoads() = runTest(dispatcher) {
        val loaded = CompletableDeferred<AppPreferences>()
        var fail = true
        val fixture = SignedUpdateFixture()
        val (release, digest) = fixture.verifier.manifest(fixture.sign(fixture.json().withField("maxForcedVersionCode", 9)), "stable")
        val source = object : androidx.datastore.core.DataStore<AppPreferences> {
            override val data = kotlinx.coroutines.flow.flow {
                if (fail) throw java.io.IOException("private stored data")
                emit(loaded.await()); awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (AppPreferences) -> AppPreferences) = transform(loaded.await())
        }
        val repository = appPreferencesRepositoryFixture(source, backgroundScope, fixture.verifier::manifest)
        val store = UpdateCheckStore(repository, fixture.request.packageName, 9,
            verifyCached = { body, channel -> fixture.verifier.manifest(body, channel).first })
        val model = appUpdateViewModelFixture(app, store, { count++; update })
        models.put("loading-policy", model)
        model.configure(true, false, true); runCurrent()
        assertFalse(model.state.value.ready)
        assertEquals(PreferencesFailureKind.Storage, model.state.value.loadFailure?.kind)
        assertTrue(model.state.value.loadFailure!!.detail.contains("IOException"))
        assertFalse(model.state.value.loadFailure!!.detail.contains("private stored data"))
        assertEquals(0, count)
        fail = false; model.retryLoading(); runCurrent()
        assertFalse(model.state.value.ready)
        assertNull(model.state.value.loadFailure)
        loaded.complete(AppPreferences(policies = mapOf("${fixture.request.packageName}:stable" to
            AcceptedUpdatePolicy(release.policyRevision, digest, 9, release.versionCode, release.signedManifest))))
        runCurrent()
        assertTrue(model.state.value.ready); assertTrue(model.state.value.required)
        assertNull(model.state.value.loadFailure)
        assertEquals(0, count)
    }

    @Test fun analyticsDeduplicatesAValidatedVersionAcrossRepeatedChecks() = runTest(dispatcher) {
        val statistics = RecordingAnalyticsBackend()
        statistics.start(app)
        val model = model()
        model.configure(false, true, true)
        repeat(3) { model.checkManually(); runCurrent() }
        assertEquals(listOf("update_available"), statistics.events.map { it.first })
        assertEquals(mapOf("target_version" to "1.2.0", "update_channel" to "stable"), statistics.events.single().second)
    }

    @Test fun disablingRemindersKeepsSilentAndManualChecksEnabled() = runTest(dispatcher) {
        val model = model()
        model.configure(reminders = false, allowed = true, inForeground = true)
        runCurrent()
        assertEquals(1, count)
        assertEquals(update.release, model.state.value.release)
        assertFalse(model.state.value.noticeVisible)
        assertFalse(model.state.value.visible)
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(2, count)
        model.presentIfAllowed(true)
        assertTrue(model.state.value.visible)
        assertFalse(model.state.value.noticeVisible)
    }

    @Test fun enablingBetaCancelsTheOldCheckAndChecksImmediatelyWithRemindersDisabled() = runTest(dispatcher) {
        val pending = CompletableDeferred<UpdateCheckResult>()
        val model = model { count++; if (count == 1) pending.await() else update }
        model.configure(true, true, true)
        runCurrent()
        assertEquals(1, count)
        updateStoreFixture(prefs, "v3").repository.update { it.copy(updateChannel = "beta") }
        model.configure(false, true, true)
        runCurrent()
        assertEquals(2, count)
        assertFalse(model.state.value.checking)
        pending.complete(UpdateCheckResult(UpdateCheckReason.CurrentOrNewer))
        runCurrent()
        assertEquals(update.release, model.state.value.release)
    }

    @Test fun disablingBetaCancelsThePendingCheckWithoutStartingStableButAllowsAManualCheck() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v3")
        store.repository.update { it.copy(updateChannel = "beta") }
        val pending = CompletableDeferred<UpdateCheckResult>()
        val channels = mutableListOf<String>()
        val model = model {
            channels += store.channel
            if (channels.size == 1) withContext(NonCancellable) { pending.await() }
            else UpdateCheckResult(UpdateCheckReason.NoPublishedRelease)
        }
        model.configure(false, true, true); runCurrent()
        model.checkManually(); runCurrent()
        assertTrue(model.state.value.checking)
        store.repository.update { it.copy(updateChannel = "stable") }; runCurrent()
        // Compose and lifecycle callbacks can configure again after the repository observer.
        repeat(2) { model.configure(false, true, true); runCurrent() }
        assertTrue(store.automaticDue(time))
        assertEquals(listOf("beta"), channels)
        assertFalse(model.state.value.checking)
        pending.complete(update.copy(release = update.release!!.copy(channel = "beta"))); runCurrent()
        assertNull(model.state.value.release)
        assertFalse(model.state.value.detailsPending)
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(listOf("beta", "stable"), channels)
        assertEquals(listOf(UpdateFeedback.NoRelease), events)
    }

    @Test fun disablingBetaClearsOptionalUpdateAndDefersAutomaticCheckUntilNextForeground() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v3")
        store.repository.update { it.copy(updateChannel = "beta") }
        val beta = update.copy(release = update.release!!.copy(channel = "beta"))
        store.cacheRelease(beta.release)
        val channels = mutableListOf<String>()
        val model = model {
            channels += store.channel
            if (store.channel == "beta") beta else UpdateCheckResult(UpdateCheckReason.CurrentOrNewer)
        }
        model.configure(true, true, true); runCurrent()
        model.openDetails()
        assertTrue(model.state.value.visible)
        assertTrue(model.state.value.noticeVisible)
        store.repository.update { it.copy(updateChannel = "stable") }; runCurrent()
        model.configure(false, true, true); model.configure(true, true, true); runCurrent()
        assertEquals(listOf("beta"), channels)
        assertNull(model.state.value.release)
        assertFalse(model.state.value.visible)
        assertFalse(model.state.value.noticeVisible)
        assertTrue(events.isEmpty())
        model.configure(true, true, false)
        model.configure(true, true, true); runCurrent()
        assertEquals(listOf("beta", "stable"), channels)
        assertTrue(events.isEmpty())
    }

    @Test fun disablingBetaRetainsConfirmedForcedUpdateWithoutRechecking() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v3")
        store.repository.update { it.copy(updateChannel = "beta") }
        val forced = update.copy(release = update.release!!.copy(channel = "beta", versionCode = 10, maxForcedVersionCode = 9))
        store.cacheRelease(forced.release)
        val model = model { count++; forced }
        model.configure(true, true, true); runCurrent()
        store.repository.update { it.copy(updateChannel = "stable") }; runCurrent()
        model.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        assertEquals("beta", model.state.value.release?.channel)
        assertTrue(model.state.value.required)
        assertTrue(model.state.value.visible)
        assertTrue(events.isEmpty())
    }

    @Test fun automaticChecksAreThrottledAcrossForegroundsAndRestartsButNewInstallVersionChecksAgain() = runTest(dispatcher) {
        val first = model()
        first.configure(true, true, true); runCurrent()
        first.configure(true, true, false)
        first.configure(true, true, true); runCurrent()
        val restarted = model()
        restarted.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        model("v4").configure(true, true, true); runCurrent()
        assertEquals(2, count)
        time += UpdateCheckStore.DAY - 1
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(2, count)
        time++
        restarted.configure(true, true, true); runCurrent()
        assertEquals(3, count)
    }

    @Test fun disabledRemindersPreserveTheCheckCooldownAcrossForegroundsAndRestarts() = runTest(dispatcher) {
        val first = model()
        first.configure(false, true, true); runCurrent()
        first.configure(false, true, false)
        first.configure(false, true, true); runCurrent()
        val restarted = model()
        restarted.configure(false, true, true); runCurrent()
        assertEquals(1, count)
        time += UpdateCheckStore.DAY
        restarted.configure(false, true, true); runCurrent()
        assertEquals(2, count)
        assertFalse(restarted.state.value.noticeVisible)
        assertFalse(restarted.state.value.visible)
    }

    @Test fun automaticFailureRetriesAfterOneHourAcrossRestartsAndSuccessRestoresDailyInterval() = runTest(dispatcher) {
        var fail = true
        val check: suspend () -> UpdateCheckResult = {
            count++
            if (fail) throw java.io.IOException("offline")
            UpdateCheckResult(UpdateCheckReason.CurrentOrNewer)
        }
        model(check = check).configure(true, true, true); runCurrent()
        assertEquals(1, count)
        assertTrue(events.isEmpty())
        time += UpdateCheckStore.HOUR - 1
        val restarted = model(check = check)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        fail = false
        time++
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(2, count)
        assertTrue(events.isEmpty())
        time += UpdateCheckStore.DAY - 1
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(2, count)
        time++
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(3, count)
    }

    @Test fun failureCooldownStartsWhenTheRequestFailsAndRepeatedFailuresStayHourly() = runTest(dispatcher) {
        val gate = CompletableDeferred<UpdateCheckResult>()
        val first = model { count++; gate.await() }
        first.configure(true, true, true); runCurrent()
        time += UpdateCheckStore.HOUR / 2
        gate.completeExceptionally(java.io.IOException("offline")); runCurrent()
        assertTrue(events.isEmpty())
        time += UpdateCheckStore.HOUR - 1
        val restarted = model { count++; error("offline") }
        restarted.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        time++
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(2, count)
        time += UpdateCheckStore.HOUR
        restarted.configure(true, true, false)
        restarted.configure(true, true, true); runCurrent()
        assertEquals(3, count)
        assertTrue(events.isEmpty())
    }

    @Test fun manualTapJoinsAutomaticRequestAndReceivesItsError() = runTest(dispatcher) {
        val gate = CompletableDeferred<UpdateCheckResult>()
        val model = model { count++; gate.await() }
        model.configure(true, true, true); runCurrent()
        model.checkManually(); model.checkManually()
        assertEquals(1, count)
        gate.completeExceptionally(java.io.IOException("offline")); runCurrent()
        assertEquals(listOf(UpdateFeedback.Network), events)
        assertFalse(model.state.value.checking)
    }

    @Test fun automaticFailureStaysSilentAndManualRetryBypassesCooldown() = runTest(dispatcher) {
        val model = model { count++; error("offline") }
        model.configure(true, true, true); runCurrent()
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(2, count)
        assertEquals(listOf(UpdateFeedback.Failed), events)
    }

    @Test fun rejectedMetadataHasSpecificManualFeedbackAndPreservesTheKnownUpdate() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v3")
        store.cacheRelease(update.release)
        val previousPolicies = store.repository.snapshot().policies
        for ((reason, feedback) in listOf(UpdateMetadataRejection.Stale to UpdateFeedback.StaleMetadata,
            UpdateMetadataRejection.Conflict to UpdateFeedback.ConflictingMetadata,
            UpdateMetadataRejection.Invalid to UpdateFeedback.InvalidMetadata)) {
            events.clear()
            val gate = CompletableDeferred<UpdateCheckResult>()
            val model = model { gate.await() }
            model.configure(true, true, true); runCurrent()
            model.checkManually(); runCurrent()
            gate.completeExceptionally(UpdateMetadataRejected(reason, "rejected")); runCurrent()
            assertEquals(listOf(feedback), events)
            assertEquals(update.release!!.versionCode, model.state.value.release!!.versionCode)
            assertEquals(previousPolicies, store.repository.snapshot().policies)
            assertFalse(model.state.value.checking)
        }
    }

    @Test fun automaticMetadataRejectionStaysSilentAndManualCheckRetries() = runTest(dispatcher) {
        val model = model { count++; throw UpdateMetadataRejected(UpdateMetadataRejection.Stale, "rejected") }
        model.configure(true, true, true); runCurrent()
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(2, count)
        assertEquals(listOf(UpdateFeedback.StaleMetadata), events)
        assertFalse(model.state.value.checking)
    }

    @Test fun serviceFailureHasSpecificManualFeedbackAndStopsChecking() = runTest(dispatcher) {
        val model = model { count++; throw UpdateServiceUnavailable() }
        model.configure(true, true, true); runCurrent()
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(2, count)
        assertEquals(listOf(UpdateFeedback.Service), events)
        assertFalse(model.state.value.checking)
    }

    @Test fun partialCheckNamesTheUnavailableChannelAndRetainsKnownUpdateWithoutOpeningDetails() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v3")
        store.cacheRelease(update.release)
        for ((resolved, feedback) in listOf("stable" to UpdateFeedback.BetaUnavailable,
            "beta" to UpdateFeedback.StableUnavailable)) {
            events.clear()
            val model = model { UpdateCheckResult(UpdateCheckReason.PartiallyChecked, update.release,
                availableChannels = emptySet(), resolvedChannels = setOf(resolved)) }
            model.configure(true, true, true); runCurrent()
            model.checkManually(); runCurrent()
            assertEquals(listOf(feedback), events)
            assertEquals(update.release!!.versionCode, model.state.value.release!!.versionCode)
            assertFalse(model.state.value.checking)
            assertFalse(model.state.value.detailsPending)
            model.presentIfAllowed(true)
            assertFalse(model.state.value.visible)
        }
    }

    @Test fun partialAutomaticCheckRetriesHourlyAndManualCheckBypassesCooldown() = runTest(dispatcher) {
        val check: suspend () -> UpdateCheckResult = {
            count++
            UpdateCheckResult(UpdateCheckReason.PartiallyChecked, resolvedChannels = setOf("stable"))
        }
        val model = model(check = check)
        model.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        assertTrue(events.isEmpty())
        time += UpdateCheckStore.HOUR - 1
        model.configure(true, true, false); model.configure(true, true, true); runCurrent()
        assertEquals(1, count)
        time++
        model.configure(true, true, false); model.configure(true, true, true); runCurrent()
        assertEquals(2, count)
        model.checkManually(); runCurrent()
        assertEquals(3, count)
        assertEquals(listOf(UpdateFeedback.BetaUnavailable), events)
    }

    @Test fun staleMetadataKeepsTheForcedUpdateAndShowsTheSpecificReason() = runTest(dispatcher) {
        val store = updateStoreFixture(prefs, "v9")
        store.cacheRelease(UpdateRelease(10, "1.5.0", "更新", "https://github.com/release", maxForcedVersionCode = 9))
        val model = model("v9") { throw UpdateMetadataRejected(UpdateMetadataRejection.Stale, "rejected") }
        model.configure(false, true, true); runCurrent()
        assertTrue(model.state.value.required)
        assertEquals(10, model.state.value.release!!.versionCode)
        assertTrue(model.state.value.download.error!!.contains("更新信息已过期"))
        assertTrue(events.isEmpty())
        model.checkManually(); runCurrent()
        assertEquals(listOf(UpdateFeedback.StaleMetadata), events)
        assertTrue(model.state.value.required)
    }

    @Test fun disablingRemindersKeepsThePendingCheckAndManualResult() = runTest(dispatcher) {
        val gate = CompletableDeferred<UpdateCheckResult>()
        val model = model { count++; gate.await() }
        model.configure(true, true, true); runCurrent()
        assertFalse("Automatic checks have no visible loading", model.state.value.checking)
        model.configure(false, true, true)
        model.checkManually(); runCurrent()
        assertEquals(1, count)
        assertTrue(model.state.value.checking)
        gate.complete(update); runCurrent()
        assertEquals(update.release, model.state.value.release)
        assertFalse(model.state.value.noticeVisible)
        model.presentIfAllowed(true)
        assertTrue(model.state.value.visible)
        model.configure(true, true, true)
        model.configure(false, true, true)
        assertTrue("Turning off reminders does not close manually opened details", model.state.value.visible)
    }

    @Test fun revokingNetworkConsentCancelsTheRequestAndRejectsItsLateResponse() = runTest(dispatcher) {
        val gate = CompletableDeferred<UpdateCheckResult>()
        val model = model { withContext(NonCancellable) { gate.await() } }
        model.configure(true, true, true); runCurrent()
        assertFalse("Automatic checks have no visible loading", model.state.value.checking)
        model.configure(false, false, true)
        gate.complete(update); runCurrent()
        assertFalse(model.state.value.checking)
        assertNull(model.state.value.release)
        model.presentIfAllowed(true)
        assertFalse(model.state.value.visible)
    }

    @Test fun automaticResultsOnlyShowANoticeAndDetailsRequireATap() = runTest(dispatcher) {
        val model = model()
        model.configure(true, true, true); runCurrent()
        assertTrue(model.state.value.noticeVisible)
        assertTrue(events.isEmpty())
        model.presentIfAllowed(false)
        assertFalse(model.state.value.visible)
        model.presentIfAllowed(true)
        assertFalse(model.state.value.visible)
        model.openDetails()
        assertTrue(model.state.value.visible)
        model.presentIfAllowed(false)
        assertFalse("Details close when leaving a page with an update entry", model.state.value.visible)
        model.configure(true, true, false)
        model.openDetails()
        model.presentIfAllowed(true)
        assertFalse(model.state.value.visible)
        model.configure(true, true, true)
        model.presentIfAllowed(true)
        assertFalse(model.state.value.visible)
        model.openDetails()
        assertTrue(model.state.value.visible)
        model.dismiss(); model.presentIfAllowed(true)
        assertFalse(model.state.value.visible)
        assertTrue("Closing details keeps the notice available", model.state.value.noticeVisible)
    }

    @Test fun dismissedNoticesStayHiddenAcrossRestartsFor24HoursButManualChecksStillShowDetails() = runTest(dispatcher) {
        val model = model()
        model.configure(true, true, true); runCurrent()
        model.dismissNotice(); runCurrent()
        assertFalse(model.state.value.noticeVisible)
        val restarted = model()
        restarted.configure(true, true, true); runCurrent()
        assertNull(restarted.state.value.release)
        assertFalse(restarted.state.value.noticeVisible)
        time += UpdateCheckStore.DAY - 1
        restarted.configure(true, true, true); runCurrent()
        assertFalse(restarted.state.value.noticeVisible)
        restarted.checkManually(); runCurrent()
        restarted.presentIfAllowed(true)
        assertTrue(restarted.state.value.visible)
        assertFalse(restarted.state.value.noticeVisible)
        restarted.dismiss()
        time++
        restarted.configure(true, true, true); runCurrent()
        assertTrue(restarted.state.value.noticeVisible)
        assertFalse(restarted.state.value.visible)
    }

    @Test fun aDifferentReleaseIsNotHiddenByThePreviousDismissal() = runTest(dispatcher) {
        var result = update
        val model = model { result }
        model.configure(true, true, true); runCurrent()
        model.dismissNotice(); runCurrent()
        result = update.copy(release = update.release!!.copy(versionCode = 5, versionName = "1.3.0"))
        model.checkManually(); runCurrent()
        assertTrue(model.state.value.noticeVisible)
    }

    @Test fun unsignedDisplayResultsAreKeptOnlyInTheCurrentSession() = runTest(dispatcher) {
        val current = model()
        current.configure(true, true, true); runCurrent()
        assertEquals(update.release, current.state.value.release)
        val restarted = model { throw java.io.IOException("offline") }
        assertNull(restarted.state.value.release)
        restarted.checkManually(); runCurrent()
        assertNull(restarted.state.value.release)
    }

    @Test fun noticesRespectTheReminderSwitchAndPreview() = runTest(dispatcher) {
        val model = model()
        assertNull(model.state.value.release)
        model.configure(true, true, true); runCurrent()
        assertTrue(model.state.value.noticeVisible)
        model.configure(false, true, true)
        assertFalse(model.state.value.noticeVisible)
        model.configure(true, true, true)
        assertTrue(model.state.value.noticeVisible)
        model.configure(true, false, true)
        assertFalse(model.state.value.noticeVisible)
    }

    @Test fun ordinaryReleaseExpiringInTheRunningProcessIsClearedAfterAFailedManualCheck() = runTest(dispatcher) {
        var fail = false
        val expiring = update.copy(release = update.release!!.copy(expiresAt = kotlin.time.Instant.fromEpochMilliseconds(time + 1000)))
        val model = model { if (fail) throw java.io.IOException("offline") else expiring }
        model.configure(true, true, true); runCurrent()
        assertTrue(model.state.value.noticeVisible)
        time += 1000
        fail = true
        model.checkManually(); runCurrent()
        assertNull(model.state.value.release)
        assertFalse(model.state.value.noticeVisible)
        assertFalse(model.state.value.visible)
        assertEquals(listOf(UpdateFeedback.Network), events)
    }

    @Test fun manualDialogsWaitForAPageWithAnUpdateEntry() = runTest(dispatcher) {
        val model = model()
        model.configure(false, true, true)
        model.checkManually(); runCurrent()
        model.presentIfAllowed(false)
        assertFalse(model.state.value.visible)
        model.presentIfAllowed(true)
        assertTrue(model.state.value.visible)
    }

    @Test fun previewAndSignedOutScreensDoNotMakeRequests() = runTest(dispatcher) {
        val model = model()
        model.configure(true, false, true)
        model.checkManually(); runCurrent()
        assertEquals(0, count)
        assertEquals(listOf(UpdateFeedback.Preview), events)
        model.configure(true, true, false)
        model.checkManually(); runCurrent()
        assertEquals(0, count)
    }

    @Test fun missingReleasesAndIncompatibleDevicesDoNotClaimToBeCurrent() = runTest(dispatcher) {
        for ((reason, feedback) in listOf(UpdateCheckReason.CurrentOrNewer to UpdateFeedback.Current,
            UpdateCheckReason.NoPublishedRelease to UpdateFeedback.NoRelease,
            UpdateCheckReason.NoCompatibleRelease to UpdateFeedback.Incompatible)) {
            val model = model { UpdateCheckResult(reason) }
            model.configure(false, true, true)
            model.checkManually(); runCurrent()
            assertEquals(feedback, events.last())
            assertNull(model.state.value.release)
        }
    }

    @Test fun confirmedNoUpdateClearsSignedCacheAcrossRestartsAndLaterChecksCanRestoreIt() = runTest(dispatcher) {
        for (reason in listOf(UpdateCheckReason.CurrentOrNewer, UpdateCheckReason.NoPublishedRelease,
            UpdateCheckReason.NoCompatibleRelease)) {
            val identity = app.getSharedPreferences("withdrawn-$reason", Context.MODE_PRIVATE)
            val store = updateStoreFixture(identity, "v3")
            store.cacheRelease(update.release)
            val accepted = store.repository.snapshot().policies.values.single()
            var outcome = update
            var checks = 0
            fun fresh() = appUpdateViewModelFixture(app, updateStoreFixture(identity, "v3"),
                { checks++; outcome }) { time }.also { models.put("withdrawn-$reason-$checks", it) }
            val first = fresh()
            first.configure(true, true, true); runCurrent()
            assertNotNull(first.state.value.release)
            first.openDetails()
            outcome = UpdateCheckResult(reason)
            first.checkManually(); runCurrent()
            assertNull(first.state.value.release)
            assertFalse(first.state.value.visible)
            assertFalse(first.state.value.noticeVisible)
            assertFalse(first.state.value.detailsPending)
            assertEquals(UpdateDownloadPhase.Idle, first.state.value.download.phase)
            assertEquals(accepted.copy(cachedAvailable = false), store.repository.snapshot().policies.values.single())

            val restarted = fresh()
            restarted.configure(true, true, true); runCurrent()
            assertNull(restarted.state.value.release)
            assertFalse(restarted.state.value.noticeVisible)
            assertEquals(2, checks)
            store.repository.update { it.copy(updateChannel = "beta") }; runCurrent()
            assertNull(restarted.state.value.release)
            outcome = update
            restarted.checkManually(); runCurrent()
            assertNotNull(restarted.state.value.release)
            assertNotNull(fresh().state.value.release)
        }
    }

    @Test fun skipSuppressesAutomaticBannerButManualChecksStillShowDetails() = runTest(dispatcher) {
        val model = model()
        model.configure(true, true, true); runCurrent()
        model.openDetails(); model.skip(); runCurrent()
        assertFalse(model.state.value.noticeVisible)
        assertFalse(model.state.value.visible)
        model.checkManually(); runCurrent(); model.presentIfAllowed(true)
        assertTrue(model.state.value.visible)
        assertEquals(2, count)
    }

    @Test fun forcedUpdatesBlockEveryDismissalAndSurviveCheckFailureAndSwitchChanges() = runTest(dispatcher) {
        var fail = false
        val forced = update.copy(release = update.release!!.copy(versionCode = 10, maxForcedVersionCode = 9))
        val model = model { if (fail) throw java.io.IOException("offline") else forced }
        model.configure(true, true, true); runCurrent()
        assertTrue(model.state.value.required)
        assertTrue(model.state.value.visible)
        assertFalse(model.state.value.noticeVisible)
        model.dismiss(); model.ignore(); model.skip(); runCurrent(); model.dismissNotice(); runCurrent(); model.presentIfAllowed(false)
        assertTrue(model.state.value.visible)
        model.configure(false, true, true)
        assertTrue(model.state.value.visible)
        fail = true
        model.checkManually(); runCurrent()
        assertTrue(model.state.value.required)
        assertTrue(model.state.value.visible)
        model.configure(false, true, false)
        assertFalse(model.state.value.visible)
        model.configure(false, true, true)
        assertTrue(model.state.value.visible)
    }

    @Test fun disabledRemindersStillDiscoverAndEnforceANewForcedUpdate() = runTest(dispatcher) {
        val forced = update.copy(release = update.release!!.copy(versionCode = 10, maxForcedVersionCode = 9))
        val model = model { count++; forced }
        assertNull(model.state.value.release)
        model.configure(false, true, true); runCurrent()
        assertEquals(1, count)
        assertTrue(model.state.value.required)
        assertTrue(model.state.value.visible)
        assertFalse(model.state.value.noticeVisible)
        model.dismiss(); model.ignore(); model.skip(); runCurrent(); model.dismissNotice(); runCurrent()
        assertTrue(model.state.value.visible)
    }

    @Test fun manualRecheckKeepsAnActiveDownloadDialogOpenForTheSameApk() = runTest(dispatcher) {
        val started = CompletableDeferred<Unit>()
        val finish = java.util.concurrent.CountDownLatch(1)
        val installer = appUpdateInstallerFixture(app, fixtureUpdateHttp { url ->
            object : HttpFixture(url) {
                override fun statusCode(): Int {
                    started.complete(Unit)
                    finish.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    throw java.io.IOException("offline fixture")
                }
                override fun close() { finish.countDown() }

            }
        })
        val result = update.copy(release = update.release!!.copy(versionCode = 10, sha256 = "a".repeat(64), size = 100,
            urls = (1..5).map { "https://cdn$it.example.com/app.apk" } + "https://github.com/app.apk"))
        val checked = CompletableDeferred<UpdateCheckResult>()
        val model = appUpdateViewModelFixture(app, updateStoreFixture(prefs, "download-review"), {
            count++
            if (count == 1) result else checked.await()
        }, installer) { time }
        models.put("download-review", model)
        try {
            model.configure(true, true, true); runCurrent()
            model.openDetails()
            model.downloadAndInstall { fail("A blocked fake download cannot open the installer") }
            runCurrent()
            withContext(Dispatchers.IO) { withTimeout(2_000) { started.await() } }
            assertTrue(model.state.value.download.busy)
            model.checkManually(); runCurrent()
            assertTrue(model.state.value.visible)
            checked.complete(result); runCurrent()
            assertTrue(model.state.value.download.busy)
            assertTrue(model.state.value.visible)
            assertEquals(2, count)
            model.configure(false, true, true)
            assertTrue("Disabling update reminders must keep the active download visible", model.state.value.visible)
            model.configure(false, false, true)
            runCurrent()
            assertFalse("Cancelled downloads must leave a usable retry action", model.state.value.download.busy)
            assertEquals(UpdateDownloadPhase.Failed, model.state.value.download.phase)
        } finally { models.clear(); finish.countDown() }
    }
}
