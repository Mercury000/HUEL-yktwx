package com.mercury.yktwx

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.data.*
import com.mercury.yktwx.data.life.*
import com.mercury.yktwx.di.ApplicationScope
import com.mercury.yktwx.di.PreferencesScope
import com.mercury.yktwx.platform.AppHttpClients
import com.mercury.yktwx.platform.HttpTransport
import com.mercury.yktwx.platform.KtorTransport
import com.mercury.yktwx.ui.NetworkStateViewModel
import com.mercury.yktwx.ui.ThemeSettings
import io.ktor.client.engine.okhttp.OkHttpConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.koin.core.qualifier.named
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = YktApplication::class, sdk = [35],
    instrumentedPackages = ["androidx.core.splashscreen"], shadows = [StartupSplashShadow::class])
class AppContainerTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun activityAndViewModelsShareTheGraphAndTheOriginalActivityOwner() {
        val graph = ApplicationProvider.getApplicationContext<YktApplication>().appKoin
        val preferences = graph.get<AppPreferencesRepository>()
        assertSame(graph.get<CoroutineScope>(PreferencesScope), preferences.scope)
        assertNotSame(graph.get<CoroutineScope>(ApplicationScope), preferences.scope)
        val repository = graph.get<AccountRepository>()
        assertSame(repository, graph.get<SessionAuthority>())
        assertSame(graph.get<LifeDeviceApi>(), graph.get<LifeDeviceService>())
        assertSame(graph.get<LifeDeviceApi>(), graph.get<LifeLaundryService>())
        assertSame(graph.get<LifeDeviceApi>(), graph.get<LifeAccountService>())
        val hellobike = graph.get<HellobikeService>()
        val hellobikeStore = graph.get<HellobikeStore>()
        val hellobikeLocation = graph.get<HellobikeLocationService>()
        val clients = graph.get<AppHttpClients>()
        val serviceClient = graph.get<HttpTransport>(named("service"))
        assertSame(clients.service, serviceClient)
        assertSame(clients.publicRead, graph.get<HttpTransport>(named("public-read")))
        assertSame(clients.update, graph.get<KtorTransport>(named("update")))
        runBlocking { preferences.awaitReady() }
        fun KtorTransport.engineClient() = requireNotNull((client.engine.config as OkHttpConfig).preconfigured)
        val service = clients.service.engineClient()
        val publicRead = clients.publicRead.engineClient()
        val update = clients.update.engineClient()
        assertNotSame(service.connectionPool, publicRead.connectionPool)
        assertSame(publicRead.connectionPool, update.connectionPool)
        assertSame(service.dispatcher, update.dispatcher)
        assertSame(service.dispatcher, publicRead.dispatcher)
        assertFalse(service.retryOnConnectionFailure)
        assertFalse(service.followRedirects)
        lateinit var retainedModel: PaymentViewModel
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertSame(graph, (activity.application as YktApplication).appKoin)
                assertSame(preferences, graph.get<ThemeSettings>().repository)
                assertSame(graph.get<ViewModelProvider.Factory>(), activity.defaultViewModelProviderFactory)
                val provider = ViewModelProvider(activity, graph.get<ViewModelProvider.Factory>())
                fun activityModel(name: String): Any? {
                    val field = MainActivity::class.java.getDeclaredField(name + "\$delegate").apply { isAccessible = true }
                    return (field.get(activity) as Lazy<*>).value
                }
                val payment = activityModel("viewModel") as PaymentViewModel
                retainedModel = payment
                assertSame(preferences, activityModel("preferences"))
                assertSame(graph.get<ThemeSettings>(), activityModel("settings"))
                assertSame(graph.get<AppAnalytics>(), activityModel("analytics"))
                assertSame(payment, provider[PaymentViewModel::class.java])
                assertSame(activityModel("billViewModel"), provider[BillViewModel::class.java])
                val repositoryField = PaymentViewModel::class.java.getDeclaredField("repository").apply { isAccessible = true }
                assertSame(repository, repositoryField.get(payment))
                assertNotSame(repository.overviewReads, repository.cardReads)
                val models = listOf(AppNavigationViewModel::class, RechargeViewModel::class, FeeViewModel::class,
                    AppUpdateViewModel::class, CardServiceViewModel::class, CardPasswordViewModel::class,
                    MyViewModel::class, AvatarViewModel::class, HallViewModel::class, LifeDevicesViewModel::class,
                    Hui798ViewModel::class, NetworkStateViewModel::class)
                models.forEach { type -> assertSame(ViewModelProvider(activity)[type], provider[type]) }
                val bike = provider["hellobike-false", HellobikeViewModel::class.java]
                assertNotSame(bike, provider["hellobike-true", HellobikeViewModel::class.java])
                assertSame(bike, ViewModelProvider(activity)["hellobike-false", HellobikeViewModel::class.java])
                fun dependency(name: String) = HellobikeViewModel::class.java.getDeclaredField(name)
                    .apply { isAccessible = true }.get(bike)
                assertSame(hellobike, dependency("api"))
                assertSame(hellobikeStore, dependency("store"))
                assertSame(hellobikeLocation, dependency("location"))
                assertSame(serviceClient, HellobikeApi::class.java.getDeclaredField("client")
                    .apply { isAccessible = true }.get(hellobike))
                assertTrue(bike.state.value.restoring) // Construction alone must not read account storage.
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertSame(graph, (activity.application as YktApplication).appKoin)
                assertSame(graph.get<ViewModelProvider.Factory>(), activity.defaultViewModelProviderFactory)
                assertSame(retainedModel, ViewModelProvider(activity)[PaymentViewModel::class.java])
                assertTrue(retainedModel.viewModelScope.isActive)
            }
        }
        assertFalse(retainedModel.viewModelScope.isActive)
    }
}
