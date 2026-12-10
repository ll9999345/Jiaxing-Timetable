# 构建与测试

[返回课表首页](../README.md) · [使用指南](guide.md)

## 从源码构建 Android 版

最低系统版本为 Android 8.0（API 26）。以下命令在项目根目录运行，Windows 使用 gradlew.bat。

准备 JDK 21、Android SDK Platform 37.1 和 Android 构建工具。设置 JAVA_HOME、ANDROID_HOME，按自己的环境阅读并接受所需 SDK 许可。Gradle Wrapper 使用 9.9.3。第一次构建需要下载依赖。

~~~sh
./gradlew --no-configuration-cache :androidApp:assembleDebug
~~~

安装包在 androidApp/build/outputs/apk/debug/。常见安卓手机选择 arm64-v8a。调试包使用开发者本机的调试签名，只适合开发测试。已有同包名应用时请先核对签名并备份。卸载会清除数据和设备密钥。

正式构建使用 :androidApp:assembleRelease。默认生成未签名包。若要签名，将自己的 release.p12 和只含密码的 pass 放在仓库外的私有目录，设置环境变量 TIMETABLE_SIGNING_DIR 指向该目录。别名为 campus，密钥和密钥库使用相同密码。保管好签名以便后续升级。仓库不提供作者的密钥，也不自动连接旧版更新源。

## 源码目录

| 目录 | 内容 |
| --- | --- |
| `androidApp` | Android 入口、教务直连、二课服务、微信跳转、快捷方式和系统组件 |
| `shared` | 周课表、数据存储、导航和共享界面 |
| `erke-tests` | 二课资格、报名、会话和恢复规则测试 |
| `tools` | 微信配对脚本、导航图标核对和导入测试等工具 |
| `docs` | 使用、构建、隐私说明和示意图 |

## 验证

~~~sh
./gradlew --no-configuration-cache :androidApp:testDebugUnitTest :shared:verifyTimetableImport :shared:verifyCourseSync :androidApp:lintDebug
bash tools/test-rules.sh
python3 tools/check-navigation.py
# 微信连接脚本的离线测试需要 Python cryptography
python3 tools/test_link_wechat.py
~~~

隔离测试包用 -Pqa :androidApp:assembleDebug 单独构建，包名以 .qa 结尾，移除联网权限。它会重置自己的测试数据。仅在测试设备安装该包后运行下列命令。公开版使用临时生成的文字图测试本机 OCR 推理。

~~~sh
adb shell am instrument -w cn.local.jiaxing.timetable.qa/cn.local.jxda.assistant.VerificationRunner
~~~

## 范围与许可

主要维护嘉兴大学 Android 合并版。iosApp 是早期界面外壳，supabase 是可选的课程同步数据库开发样例，默认不部署。共享代码保留其他平台和厦门理工学院的部分适配，未在此版本完成这些平台的端到端验证。仓库不含个人账号、签名、会话、手机备份、学校验证码样本或私人对话。

代码沿用 [Apache License 2.0](../LICENSE)。上游版权和改动见 [NOTICE](../NOTICE)，依赖及模型各自适用其许可证，见[第三方说明](../THIRD_PARTY_NOTICES.md)。提交问题时仅附脱敏复现步骤和版本，勿上传密码、票据、付款码、成绩或完整日志。
