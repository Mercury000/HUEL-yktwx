# 开发说明

## 环境与配置

使用 JDK 22、Android SDK Platform 37.2 和仓库自带的 Gradle Wrapper。`local.properties` 只用于本机配置，不提交到 Git。环境变量优先于本机属性：

| 环境变量 | 本机属性 | 用途 |
| --- | --- | --- |
| `PANGGUI_API_SECRET` | `panggui.apiSecret` | 胖乖接口配置 |
| `HUI798_API_GATEWAY` | `hui798.apiGateway` | 798 网关，默认 `https://i.ilife798.com/api/v1` |
| `HUI798_SIGN_SALT` | `hui798.signSalt` | 798 登录签名配置 |
| `UMENG_APP_KEY` | `umeng.appKey` | 正式统计应用 |
| `UMENG_CHANNEL` | `umeng.channel` | 安装分发渠道 |

缺少生活服务配置的 debug 包仍可编译，对应平台无法登录。Actions 通过同名 Secrets 注入接口配置，release 缺少 798 签名配置时失败，PR 不注入接口 Secrets。统计开关规则见[使用统计](analytics.md)。

依赖版本由 `gradle/libs.versions.toml` 维护。Miuix 使用 Maven Central 的 `0.9.5-rc06`，不再依赖 GitHub Packages 凭证；该版本基于 Kotlin `2.5.0`，图标统一由 `miuix-icons-symbol` 提供，Android 端通过 Compose BOM `2026.11.01` 对齐 Compose `1.13.0`。升级说明见 [Miuix changelog](https://github.com/compose-miuix-ui/miuix/releases/tag/v0.9.5-rc06)。密钥、签名和真实支付数据不提交。

Miuix 的 Android AAR 要求 `compileSdk` 至少为 37.2。`BlurTopAppBar` 已成为内部 API，应用改用公开的 `TopAppBarLayout`，保留原有的标题透明度联动并向 `titleBlurRadius` 传入 `0.dp`。

## 构建与预览

在仓库根目录执行 `./gradlew :app:assembleDebug`、`:app:assemblePreview` 或 `:app:assembleRelease`，Windows 使用 `.\gradlew.bat`。APK 位于 `app/build/outputs/apk/<变体>/`，本地 release 未签名。

iOS 16 及以上版本的应用构建需要 macOS、Xcode、Python 3 和 XcodeGen。从仓库根目录运行以下命令。

```sh
python3 .github/scripts/prepare_ios_payment_sdks.py
cd iosApp
xcodegen generate
open CaiXiaoTong.xcodeproj
```

准备脚本固定支付宝 SDK 15.8.30 与银联 Mini 3.6.2 的官方下载地址和 SHA-256，校验后解压到已忽略的 `iosApp/Vendor/`。更新版本时同步核对摘要、SDK 头文件、资源与 `project.yml`。Xcode 的 `embedAndSignAppleFrameworkForXcode` 阶段同步共享框架。CI 生成未签名 IPA。自签时保留应用回调 Scheme `yktwx`，更换 Bundle ID 后需重新核对应用绑定与支付回调。

Windows 可在仓库根目录运行 `.\gradlew.bat :shared:compileKotlinIosArm64 '-Pkotlin.native.enableKlibsCrossCompilation=true'` 检查 Kotlin/Native 共享层。Swift、Objective-C、SDK 链接和 IPA 打包仍需 macOS 验证。

macOS 上运行 `bash iosApp/Tests/run-payment-bridge.sh` 可单独验证支付桥。CI 在准备支付 SDK 前执行该测试，使用模拟窗口、前后台通知和支付回调编译 `PaymentBridge.swift`，检查订单原样传递、取消、重复回调和超时。测试不发起交易。真实渠道兼容性和系统回跳仍需设备验收。

debug 与 release 使用正式包名，preview 使用 `.preview` 后缀。覆盖安装需要相同包名与签名。版本读取 `version.txt` 和 `ci-version.properties`，CI 只有显式设置 `APP_BUILD_VERSION_FILE` 才读取生成文件。

`debug` / `preview` 使用 `app/src/uiPreview/kotlin/` 的虚构数据，`release` 使用 `app/src/production/kotlin/` 的禁用实现。正式包不能通过预览参数开启虚构账户。

```powershell
adb install -r app/build/outputs/apk/preview/app-preview.apk
adb shell am start -n com.mercury.yktwx.preview/com.mercury.yktwx.MainActivity --ez ui_preview true
```

应用允许截图；常规模式下，付款码在屏幕内展示（含放大弹窗）时通过 Android 截图回调显示使用提醒，进入后台或离开页面后停止监听。预览模式不弹提醒，不读取真实账户、不请求业务服务，不能用于付款。

## 测试

按改动范围选择直接相关的测试，例如：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.mercury.yktwx.data.YktApiLoginTest"
.\gradlew.bat :app:testReleaseUnitTest --tests "com.mercury.yktwx.UiPreviewIsolationTest"
python -m unittest discover -s .github/scripts -p "test_verify_profiles.py"
```

数据与界面测试使用独立样本和模拟响应。额外的本地验证脚本放在已忽略的 `.agent/`，不提交到 CI 目录；只有 CI 实际调用的验证脚本维护在 `.github/scripts/`。

本地依赖的来源、摘要及许可证见 [app/libs/README.md](../app/libs/README.md)，版权与许可声明随对应源码保留。
