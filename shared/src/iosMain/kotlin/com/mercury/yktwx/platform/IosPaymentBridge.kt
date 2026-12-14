package com.mercury.yktwx.platform

interface IosPaymentCallback {
    fun onResult(status: String?)
}

interface IosPaymentBridge {
    fun launch(token: String, method: String, payload: String, callback: IosPaymentCallback): Boolean
    fun cancel(token: String)
}

object IosPayments {
    private var bridge: IosPaymentBridge? = null

    fun install(bridge: IosPaymentBridge) {
        this.bridge = bridge
    }

    internal fun launch(token: String, method: String, payload: String, callback: IosPaymentCallback): Boolean =
        bridge?.launch(token, method, payload, callback) == true

    internal fun cancel(token: String) {
        bridge?.cancel(token)
    }
}
