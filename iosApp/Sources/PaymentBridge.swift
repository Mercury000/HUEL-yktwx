import UIKit
import CaiXiaoTongShared

final class PaymentBridge: NSObject, IosPaymentBridge {
    static let shared = PaymentBridge()
    private let scheme = "yktwx"
    private var pending: (token: String, method: String, callback: IosPaymentCallback)?
    private var launchTimeout: DispatchWorkItem?
    private var returnTimeout: DispatchWorkItem?
    private var handedOff = false
    private var receivedReturnURL = false
    private weak var presentingController: UIViewController?

    override init() {
        super.init()
        NotificationCenter.default.addObserver(self, selector: #selector(backgrounded),
            name: UIApplication.didEnterBackgroundNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(cancelReturn),
            name: UIApplication.willResignActiveNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(returned),
            name: UIApplication.didBecomeActiveNotification, object: nil)
    }

    @objc private func cancelReturn() {
        returnTimeout?.cancel()
        returnTimeout = nil
    }

    @objc private func backgrounded() {
        guard pending != nil else { return }
        handedOff = true
        launchTimeout?.cancel()
        cancelReturn()
    }

    @objc private func returned() {
        guard handedOff, let request = pending, UIApplication.shared.applicationState == .active else { return }
        cancelReturn()
        let token = request.token
        let waitingForDismissal = presentingController?.presentedViewController != nil
        let wait = DispatchWorkItem { [weak self] in
            guard let self = self, self.pending?.token == token,
                  UIApplication.shared.applicationState == .active else { return }
            if waitingForDismissal || self.presentingController?.presentedViewController != nil {
                self.returned()
                return
            }
            self.finish(token: token, status: nil)
        }
        returnTimeout = wait
        DispatchQueue.main.asyncAfter(deadline: .now() + 1, execute: wait)
    }

    func launch(token: String, method: String, payload: String, callback: IosPaymentCallback) -> Bool {
        guard Thread.isMainThread, pending == nil, !payload.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              let controller = Self.rootController() else { return false }
        presentingController = controller
        handedOff = false
        receivedReturnURL = false
        pending = (token, method, callback)
        let wait = DispatchWorkItem { [weak self] in
            guard let self = self, self.pending?.token == token, !self.handedOff else { return }
            if self.presentingController?.presentedViewController != nil {
                self.handedOff = true
                self.returned()
            } else {
                self.finish(token: token, status: "launch_failed")
            }
        }
        launchTimeout = wait
        DispatchQueue.main.asyncAfter(deadline: .now() + 15, execute: wait)
        if method == "13" {
            CXTPayAlipay(payload, scheme) { [weak self] status in
                self?.sdkResult(token: token, status: status)
            }
            return true
        }
        if method == "52", CXTPayUnion(payload, scheme, controller) { return true }
        cancel(token: token)
        return false
    }

    func cancel(token: String) {
        guard pending?.token == token else { return }
        pending = nil
        launchTimeout?.cancel()
        launchTimeout = nil
        cancelReturn()
        handedOff = false
        presentingController = nil
    }

    func handle(url: URL) {
        guard url.scheme?.lowercased() == scheme, url.host?.lowercased() != "hellobike-pay",
              let request = pending else { return }
        guard handedOff else { return }
        if url.host?.lowercased() == "safepay" {
            guard request.method == "13" else { return }
            receivedReturnURL = true
            CXTHandleAlipay(url) { _ in }
        } else if request.method == "52" {
            CXTHandleUnion(url) { _ in }
        }
    }

    private func sdkResult(token: String, status: String?) {
        if !Thread.isMainThread {
            DispatchQueue.main.async { [weak self] in self?.sdkResult(token: token, status: status) }
            return
        }
        guard !receivedReturnURL else { return }
        finish(token: token, status: status)
    }

    private func finish(token: String, status: String?) {
        guard let request = pending, request.token == token else { return }
        cancel(token: token)
        request.callback.onResult(status: status)
    }

    private static func rootController() -> UIViewController? {
        var controller = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }.first { $0.isKeyWindow }?.rootViewController
        while let presented = controller?.presentedViewController { controller = presented }
        return controller
    }
}
