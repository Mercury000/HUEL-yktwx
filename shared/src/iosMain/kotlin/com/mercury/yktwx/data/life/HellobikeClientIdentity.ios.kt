package com.mercury.yktwx.data.life

import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.createSecureKeyValueStore

internal actual fun createHellobikeIdentityStore(context: PlatformContext): HellobikeIdentityStore {
    val store = createSecureKeyValueStore(
        context,
        "hellobike_client_identity",
        "yktwx.hellobike.id.v1",
    )
    return object : HellobikeIdentityStore {
        override fun read(): String? = store.readString("ssid")
        override fun write(value: String) {
            store.writeStrings(mapOf("ssid" to value))
        }
    }
}
