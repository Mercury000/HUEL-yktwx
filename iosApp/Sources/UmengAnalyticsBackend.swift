import Foundation
import UMCommon
import CaiXiaoTongShared

final class UmengAnalyticsBackend: NSObject, AnalyticsBackend {
    private let enabled: Bool
    private let appKey: String
    private let channel: String
    private var initialized = false

    override init() {
        let info = Bundle.main
        let flag = (info.object(forInfoDictionaryKey: "CaiXiaoTongUmengEnabled") as? String)?.lowercased()
        enabled = flag == "true" || flag == "1"
        appKey = info.object(forInfoDictionaryKey: "CaiXiaoTongUmengAppKey") as? String ?? ""
        channel = info.object(forInfoDictionaryKey: "CaiXiaoTongUmengChannel") as? String ?? ""
        super.init()
    }

    func initialize() -> Bool {
        guard enabled, !appKey.isEmpty, !channel.isEmpty else {
            return false
        }
        UMConfigure.setLogEnabled(false)
        UMConfigure.setEncryptEnabled(true)
        UMConfigure.setASAEnabled(false)
        UMConfigure.setAnalyticsEnabled(true)
        UMConfigure.initWithAppkey(appKey, channel: channel)
        initialized = true
        return true
    }

    func resume(context: PlatformContext) {}

    func pause(context: PlatformContext) {}

    func disable() {
        guard initialized else {
            return
        }
        UMConfigure.setAnalyticsEnabled(false)
    }

    func event(id: String, properties: [String: String]) {
        guard initialized else {
            return
        }
        if properties.isEmpty {
            MobClick.event(id)
        } else {
            MobClick.event(id, attributes: properties)
        }
    }
}
