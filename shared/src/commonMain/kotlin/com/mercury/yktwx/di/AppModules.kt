package com.mercury.yktwx.di

import androidx.lifecycle.ViewModelProvider
import com.mercury.yktwx.*
import com.mercury.yktwx.analytics.AnalyticsBackend
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.data.*
import com.mercury.yktwx.data.life.*
import com.mercury.yktwx.platform.*
import com.mercury.yktwx.ui.ThemeSettings
import com.mercury.yktwx.ui.NetworkStateViewModel
import com.mercury.yktwx.ui.UsageConsent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

internal val ApplicationScope = named("application")
internal val PreferencesScope = named("preferences")
private val ServiceClient = named("service")
private val PublicReadClient = named("public-read")
private val UpdateClient = named("update")
private val OverviewReads = named("overview")
private val CardReads = named("card")

internal fun platformModule(context: PlatformContext, backend: AnalyticsBackend) = module {
    single { context }
    single { backend }
    single { AppAnalytics(get()) }
    single { UsageConsent(context, UsageNotice.hash, get<SecureVault>().contains("credentials"), get<AppAnalytics>()::revoke) }
    factory { createNetworkMonitor(get()) }
    single { AvatarDecoder(get()) }
    single { HellobikeClientIdentity(get()) }
    single { createHellobikeLocationService(get()) }
}

internal fun networkModule() = module {
    single { createAppHttpClients() }
    single<HttpTransport>(ServiceClient) { get<AppHttpClients>().service }
    single<HttpTransport>(PublicReadClient) { get<AppHttpClients>().publicRead }
    single<KtorTransport>(UpdateClient) { get<AppHttpClients>().update }
    single { UpdateHttp(get(UpdateClient)) }
    single { UpdateManifestVerifier() }
    single<UpdateCheckClient> { AppUpdateApi(get(), get()) }
    single { createUpdateInstaller(get(), get()) }
}

internal fun storageModule(preferences: AppPreferencesRepository?) = module {
    single(ApplicationScope) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single(PreferencesScope) { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    single { createPreferencesStore(get(), get(PreferencesScope)) }
    single {
        preferences ?: AppPreferencesRepository(get(), get(PreferencesScope),
            verifyManifest = get<UpdateManifestVerifier>()::manifest)
    }
    single { ThemeSettings(get()) }
    single {
        val verifier = get<UpdateManifestVerifier>()
        UpdateCheckStore(get(), packageName = get<PlatformContext>().updatePackageName,
            verifyCached = { body, channel -> verifier.manifest(body, channel).first })
    }
    single { SecureVault(get<PlatformContext>()) } bind Vault::class
    single { DisplayCache(get()) }
    single { LocalAvatarStore(get<PlatformContext>()) }
    single<LifeDeviceStore> { LifeDeviceAccountStore(get<PlatformContext>()) }
    single<Hui798Store> { Hui798AccountStore(get<PlatformContext>()) }
    single<HellobikeStore> { HellobikeAccountStore(get<PlatformContext>()) }
    single(OverviewReads) { SharedReadStore(get(ApplicationScope)) }
    single(CardReads) { SharedReadStore(get(ApplicationScope)) }
    single { AccountDataChanges() }
}

internal fun businessModule(repository: AccountRepository?, alipayInstalled: () -> Boolean, clientIp: () -> String) = module {
    single<YktService> { YktApi(get(ServiceClient)) }
    single<RechargeService> { RechargeApi(get(ServiceClient)) }
    single<FeeService> { FeeApi(get(ServiceClient)) }
    single<CardService> { CardServiceApi(get(ServiceClient)) }
    single<ProfileService> { ProfileApi(get(ServiceClient), get(PublicReadClient)) }
    single { LifeDeviceApi(AppConfig.PANGGUI_API_SECRET, get(ServiceClient)) } binds
        arrayOf(LifeDeviceService::class, LifeLaundryService::class, LifeAccountService::class)
    single<Hui798Service> { Hui798Api(AppConfig.HUI798_API_GATEWAY, AppConfig.HUI798_SIGN_SALT, get(ServiceClient)) }
    single<HellobikeService> {
        val identity = get<HellobikeClientIdentity>()
        HellobikeApi(client = get(ServiceClient), userAgent = identity::userAgent, ssid = identity::ssid,
            alipayInstalled = alipayInstalled, clientIp = clientIp)
    }
    single {
        repository ?: AccountRepository(service = get(), vault = get(), rechargeService = get(),
            feeService = get(), cardService = get(), profileService = get(), displayCache = get(),
            overviewReads = get(OverviewReads), cardReads = get(CardReads), dataChanges = get())
    } bind SessionAuthority::class
}

internal fun viewModelModule() = module {
    single<ViewModelProvider.Factory> { AppViewModelFactory(getKoin()) }
    viewModel { NetworkStateViewModel(get()) }
    viewModel { AppNavigationViewModel(get()) }
    viewModel { PaymentViewModel(get(), get<AppAnalytics>(), get()) }
    viewModel { HallViewModel(get(), get<AppPreferencesRepository>()) }
    viewModel { MyViewModel(get()) }
    viewModel { BillViewModel(get(), get<AppAnalytics>(), get()) }
    viewModel { RechargeViewModel(get(), get<AppAnalytics>(), get()) }
    viewModel { FeeViewModel(get(), get<AppAnalytics>(), get()) }
    viewModel { CardServiceViewModel(get(), get()) }
    viewModel { CardPasswordViewModel(get(), get()) }
    viewModel { AvatarViewModel(get(), get<AvatarDecoder>(), get()) }
    viewModel { LifeDevicesViewModel(get(), get(), get<AppAnalytics>(), get()) }
    viewModel { Hui798ViewModel(get(), get(), get<AppAnalytics>(), get()) }
    viewModel { HellobikeViewModel(get(), get(), get(), get<AppAnalytics>(), get()) }
    viewModel { AppUpdateViewModel(get(), get<UpdateCheckClient>(), get(), get<AppAnalytics>(), get()) }
}
