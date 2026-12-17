package com.mercury.yktwx.di

import androidx.compose.runtime.Composable
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioStorage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mercury.yktwx.analytics.AnalyticsBackend
import com.mercury.yktwx.analytics.AppAnalytics
import com.mercury.yktwx.analytics.NoOpAnalyticsBackend
import com.mercury.yktwx.data.AccountRepository
import com.mercury.yktwx.data.AppPreferences
import com.mercury.yktwx.data.AppPreferencesRepository
import com.mercury.yktwx.data.AppPreferencesSerializer
import com.mercury.yktwx.platform.LocalAppKoin
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.cleanupRetiredStorage
import com.mercury.yktwx.platform.createAppDirectories
import com.mercury.yktwx.platform.platformClientIp
import com.mercury.yktwx.ui.UsageConsent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import kotlin.reflect.KClass

internal fun createPreferencesStore(context: PlatformContext, scope: CoroutineScope): DataStore<AppPreferences> {
    val dirs = createAppDirectories(context)
    return DataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { AppPreferences() },
        storage = OkioStorage(
            fileSystem = dirs.fileSystem,
            serializer = AppPreferencesSerializer,
            producePath = { dirs.filesDir.resolve("datastore").resolve("app-preferences.json") },
        ),
        scope = scope,
    )
}

fun createAppKoin(
    context: PlatformContext,
    analyticsBackend: AnalyticsBackend = NoOpAnalyticsBackend,
    alipayInstalled: () -> Boolean = { false },
    clientIp: () -> String = ::platformClientIp,
    preferences: AppPreferencesRepository? = null,
    repository: AccountRepository? = null,
): Koin = koinApplication {
    modules(
        platformModule(context, analyticsBackend),
        storageModule(preferences),
        networkModule(),
        businessModule(repository, alipayInstalled, clientIp),
        viewModelModule(),
    )
}.koin

fun Koin.initializeApplicationServices() {
    get<AppAnalytics>().initialize(get<UsageConsent>().accepted)
    get<CoroutineScope>(ApplicationScope).launch(Dispatchers.IO) { cleanupRetiredStorage(get()) }
}

internal class AppViewModelFactory(private val koin: Koin) : ViewModelProvider.Factory {
    override fun <Model : ViewModel> create(modelClass: KClass<Model>, extras: CreationExtras): Model =
        koin.get(modelClass) { parametersOf(extras.createSavedStateHandle()) }
}

@Composable
internal inline fun <reified Model : ViewModel> appViewModel(key: String? = null): Model =
    viewModel(key = key, factory = LocalAppKoin.current.get<ViewModelProvider.Factory>())
