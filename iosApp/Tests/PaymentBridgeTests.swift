import Foundation
import UIKit
import CaiXiaoTongShared

private let order = "mock-order&sign=encoded%2Bvalue%3D"
private let transaction = "0000123456789012"
private let presenter = UIViewController()
private var alipayCallback: ((String?) -> Void)?
private var unionAvailable = true
private var unionLaunches = 0
private var unionReturns = 0
private var alipayReturns = 0

func CXTPayAlipay(_ payload: String, _ scheme: String, _ completion: @escaping (String?) -> Void) {
    precondition(payload == order && scheme == "yktwx")
    alipayCallback = completion
}

func CXTHandleAlipay(_ url: URL, _ completion: (String?) -> Void) {
    precondition(url.absoluteString == "yktwx://safepay/mock")
    alipayReturns += 1
    completion("6001")
    alipayCallback?("6001")
}

func CXTPayUnion(_ number: String, _ scheme: String, _ controller: UIViewController) -> Bool {
    precondition(number == transaction && scheme == "yktwx" && controller === presenter)
    unionLaunches += 1
    return unionAvailable
}

func CXTHandleUnion(_ url: URL, _ completion: (String?) -> Void) {
    precondition(url.absoluteString == "yktwx://union/mock")
    unionReturns += 1
    completion("success")
    completion("cancel")
}

private final class Results: IosPaymentCallback {
    var values: [String?] = []
    func onResult(status: String?) {
        precondition(Thread.isMainThread)
        values.append(status)
    }
}

@main
struct PaymentBridgeTests {
    static func main() {
        let bridge = PaymentBridge.shared
        let results = Results()
        let app = UIApplication.shared
        let center = NotificationCenter.default
        let alipayURL = URL(string: "yktwx://safepay/mock")!
        let unionURL = URL(string: "yktwx://union/mock")!
        func alipay(_ token: String) -> Bool {
            bridge.launch(token: token, method: "13", payload: order, callback: results)
        }
        func union(_ token: String) -> Bool {
            bridge.launch(token: token, method: "52", payload: transaction, callback: results)
        }
        func waitForResult(count: Int, timeout: TimeInterval) {
            let deadline = Date(timeIntervalSinceNow: timeout)
            while results.values.count < count && Date() < deadline {
                RunLoop.main.run(until: Date(timeIntervalSinceNow: 0.05))
            }
            precondition(results.values.count == count)
        }

        precondition(!alipay("missing-window"))
        let root = UIViewController()
        root.presentedViewController = presenter
        app.scene.windows[0].rootViewController = root
        precondition(!bridge.launch(token: "empty", method: "13", payload: "  ", callback: results))
        precondition(!bridge.launch(token: "unsupported", method: "other", payload: order, callback: results))
        unionAvailable = false
        precondition(!union("unavailable"))
        unionAvailable = true
        precondition(results.values.isEmpty)

        precondition(alipay("cancelled"))
        let stale = alipayCallback!
        precondition(!union("concurrent"))
        bridge.cancel(token: "cancelled")
        precondition(alipay("pay"))
        stale("9000")
        bridge.cancel(token: "cancelled")
        bridge.handle(url: unionURL)
        precondition(results.values.isEmpty)
        bridge.handle(url: alipayURL)
        precondition(results.values.isEmpty && alipayReturns == 0)
        alipayCallback!("9000")
        precondition(results.values == ["9000"])

        precondition(union("cancelled-union"))
        bridge.cancel(token: "cancelled-union")
        precondition(union("union"))
        bridge.handle(url: unionURL)
        precondition(results.values.count == 1 && unionReturns == 0)
        app.applicationState = .background
        center.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
        bridge.handle(url: alipayURL)
        bridge.handle(url: URL(string: "other://union/mock")!)
        bridge.handle(url: URL(string: "yktwx://hellobike-pay/mock")!)
        precondition(results.values.count == 1 && unionLaunches == 3 && unionReturns == 0)
        bridge.handle(url: unionURL)
        bridge.handle(url: unionURL)
        precondition(results.values.count == 1 && unionReturns == 2)
        app.applicationState = .active
        center.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        waitForResult(count: 2, timeout: 3)
        precondition(results.values == ["9000", nil])

        precondition(alipay("background-callback"))
        let complete = alipayCallback!
        DispatchQueue.global().async { complete("9000") }
        waitForResult(count: 3, timeout: 3)
        precondition(results.values == ["9000", nil, "9000"])

        precondition(union("return"))
        app.applicationState = .background
        center.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
        app.applicationState = .active
        center.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        center.post(name: UIApplication.willResignActiveNotification, object: nil)
        RunLoop.main.run(until: Date(timeIntervalSinceNow: 1.2))
        precondition(results.values.count == 3)
        presenter.presentedViewController = UIViewController()
        center.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        RunLoop.main.run(until: Date(timeIntervalSinceNow: 1.2))
        precondition(results.values.count == 3)
        presenter.presentedViewController = nil
        waitForResult(count: 4, timeout: 4)
        precondition(results.values[3] == nil)

        precondition(alipay("timeout"))
        let started = DispatchTime.now().uptimeNanoseconds
        waitForResult(count: 5, timeout: 20)
        precondition(DispatchTime.now().uptimeNanoseconds - started >= 14_900_000_000)
        alipayCallback!("9000")
        precondition(results.values == ["9000", nil, "9000", nil, "launch_failed"])
        precondition(alipay("after-timeout"))
        app.applicationState = .background
        center.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
        bridge.handle(url: alipayURL)
        precondition(results.values.count == 5 && alipayReturns == 1)
        app.applicationState = .active
        center.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        waitForResult(count: 6, timeout: 3)
        precondition(results.values[5] == nil)
        print("PaymentBridge passed: handoff, URL routing, cancellation, duplicate and stale callbacks, foreground and timeout")
    }
}
