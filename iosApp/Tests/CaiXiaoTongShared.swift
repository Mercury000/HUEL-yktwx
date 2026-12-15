public protocol IosPaymentCallback {
    func onResult(status: String?)
}

public protocol IosPaymentBridge {
    func launch(token: String, method: String, payload: String, callback: IosPaymentCallback) -> Bool
    func cancel(token: String)
}
