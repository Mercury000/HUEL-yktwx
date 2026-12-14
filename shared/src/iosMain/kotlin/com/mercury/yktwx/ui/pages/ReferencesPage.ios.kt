package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.data.GeneratedReferenceCatalog
import com.mercury.yktwx.platform.PlatformContext

internal actual fun referenceCatalogJson(context: PlatformContext): String =
    GeneratedReferenceCatalog.JSON
