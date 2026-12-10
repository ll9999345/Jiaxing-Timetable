# 课表 iOS 版

这是嘉兴大学个人课表的 iOS 外壳，应用名称为“课表”。课程表界面、嘉大正方教务导入脚本和本地数据层与 Android 版共用；iOS 网页导入使用系统 WKWebView，并通过 JS Bridge 把课程数据交回共享层。

此目录保留早期外壳，未验证与当前 Android 合并版功能对等。构建前请替换示例 Bundle ID。

## 在有 Xcode 的 Mac 上运行

1. 安装与当前 Kotlin/Compose 工程匹配的完整 Xcode，并首次打开一次 Xcode 接受许可、安装 iOS SDK。
2. 用 Xcode 打开 `iosApp/iosApp.xcodeproj`。
3. 选择 `iosApp` target，在 **Signing & Capabilities** 中选择自己的 Team；不要把 Team ID 或学校账号密码写进仓库。
4. 选择 iPhone 真机或 iOS Simulator，点击 Run。

第一次运行时可以先用 Simulator 验证界面；要验证教务系统登录和课程导入，需要在真机上联网运行。真机安装是否成功取决于 Xcode 的签名、Apple ID 和手机信任设置。

## 当前这台 Mac 的限制

2026-10-31 实测本机是 macOS 26.0（arm64），当前 developer directory 为 `/Library/Developer/CommandLineTools`，未安装完整 Xcode。旧文档中的 macOS 13.7.8 已过时。当前不能据此宣称 iOS 编译、模拟器或真机验证通过；需安装与工程 Kotlin/Compose 版本兼容的完整 Xcode 和 iOS SDK 后验证。

## 嘉大版移植及免费试用路线（2026-10-31 核对）

用户指定 iOS 做嘉兴大学版；厦门理工版是独立的 Android 交付。现有 iOS 外壳和共用课表界面不等于 Android 新增功能已移植。嘉大手机直连登录、凭据安全存储、验证码模型调用、成绩/考试/通知数据控制器及后台刷新仍需接入 iOS 并验证。目前没有可交付的新版嘉大 IPA。

- 免费开发工具：Xcode。无需为了编译先购买 Apple Developer Program。
- 免费个人设备测试：Apple Account 的 Personal Team；配置文件有效期 7 天，每台设备最多 3 个此类应用，需续签。
- 少量同学试用可评估 SideStore：首次安装需要电脑，后续可通过手机续签；当前官方指南要求 Wi-Fi 和 LocalDevVPN。免费签名的 7 天限制仍然存在，自动续签不能保证一直成功。
- App Store / TestFlight 分发需要开发者计划；Apple 公布标准年费 99 美元，本地币种以注册页面为准。尚未购买、注册付费计划或发布。
- SideStore 只解决安装和续签，不会使 Android APK 在 iOS 运行，也不会解除 iOS 后台调度限制。
- 可复用的开源组件：已有 Compose Multiplatform 界面；ONNX Runtime 提供 iOS 推理支持，现有 ONNX 模型的具体兼容性、输入预处理和识别结果必须在 iOS 上验证。未将任何学校凭据上传到 GitHub 或签名工具。

核对来源：
- https://developer.apple.com/help/account/basics/about-your-developer-account
- https://developer.apple.com/help/account/membership/program-enrollment/
- https://github.com/SideStore/SideStore
- https://docs.sidestore.io/docs/installation/prerequisites
- https://github.com/altstoreio/AltStore
- https://github.com/JetBrains/compose-multiplatform
- https://github.com/microsoft/onnxruntime
- https://onnxruntime.ai/docs/get-started/with-mobile.html

## 已接入的 iOS 能力

- 应用名称和显示名：`课表`
- 嘉大教务网页加载、手机/桌面 UA 切换、返回、刷新
- JS Bridge：课程、课表配置和节次配置导入
- 本地 SQLite/DataStore 数据保存
- 图片选择、文件导入/导出、系统分享
- 嘉大 HTTP 教务域名的 iOS 网络例外配置

通知调度、系统日历账户和 WebDAV 密码加密仍应在有 Xcode 和真机后做一次真实联调；目前没有伪装成已验证成功。
