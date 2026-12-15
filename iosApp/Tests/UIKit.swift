@_exported import Foundation

public final class UIViewController {
    public var presentedViewController: UIViewController?
    public init() {}
}

public final class UIWindow {
    public var rootViewController: UIViewController?
    public var isKeyWindow = true
}

public final class UIWindowScene {
    public let windows = [UIWindow()]
}

public final class UIApplication {
    public static let shared = UIApplication()
    public static let didEnterBackgroundNotification = Notification.Name("didEnterBackground")
    public static let willResignActiveNotification = Notification.Name("willResignActive")
    public static let didBecomeActiveNotification = Notification.Name("didBecomeActive")
    public enum State { case active, background }
    public var applicationState = State.active
    public let scene = UIWindowScene()
    public var connectedScenes: [AnyObject] { [scene] }
}
