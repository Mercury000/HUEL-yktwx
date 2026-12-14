package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.platform.PlatformContext

interface AndroidReferenceCatalog {
    fun referenceCatalogJson(): String
}

internal actual fun referenceCatalogJson(context: PlatformContext): String =
    (context.androidContext.applicationContext as AndroidReferenceCatalog).referenceCatalogJson()
