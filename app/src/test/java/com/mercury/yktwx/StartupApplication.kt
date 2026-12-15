package com.mercury.yktwx

import com.mercury.yktwx.data.AccountRepository
import com.mercury.yktwx.data.AppPreferencesRepository
import com.mercury.yktwx.di.createAppKoin
import com.mercury.yktwx.platform.PlatformContext

class StartupApplication : YktApplication() {
    var preferences: AppPreferencesRepository? = null
    var repository: AccountRepository? = null
    override fun initializeApplication() = Unit
    override val appKoin by lazy {
        createAppKoin(PlatformContext(this), preferences = preferences, repository = repository)
    }
}
