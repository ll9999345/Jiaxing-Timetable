# 课表 · 嘉兴大学

一个面向嘉兴大学学生的 Android 应用。把每周上课安排、学校通知、考试、成绩、第二课堂和选课放在一起。基于[时光课表](https://github.com/ShiGuangSchedule/shiguangschedule)修改，个人维护，与学校、微信及校园卡服务商无隶属关系。

![七个导航入口的两种图标，上排为未选中，下排为选中](docs/navigation.svg)

## 从哪里开始

| 入口 | 可以做什么 |
| --- | --- |
| 通知 | 按发布时间浏览多来源通知，按学院和关键词筛选，打开校方原文 |
| 考试 | 查看考试日期、时间、考场和往期安排 |
| 成绩 | 按学期或全部学期查看成绩、学分和绩点统计 |
| 课表 | 切周、查看课程、编辑安排，添加桌面组件 |
| 二课 | 查看报名记录和未读提醒，跟踪预热活动，设置不再报名的活动 |
| 抢课 | 查询教学班和余量，建立提醒或自行配置指定目标 |
| 我的 | 配置教务同步、课表外观、微信校园卡和洗澡热水入口 |

初次使用请在「我的」配置自己的教务账号并核对学期起始日。课表可读取本地缓存，更新需要连接学校服务。同步和后台提醒受网络、系统省电策略及校方登录状态影响。可能仍需本人验证。

二课与教务分别认证。先设置本人的学院、入学年份和筛选范围。监视默认关闭。仅想了解名额时使用提醒模式。启用自动提交前请核对学校规定、报名资格、时间冲突和目标。最终结果以校方记录为准。请勿高频请求、代用他人账号或绕过学校限制。

在「我的 → 校园服务」点「热水」可以打开微信「趣智校园」。连接一次后，也可以长按「课表」图标打开，或添加到系统下拉面板。扫码、选设备和用水确认由本人在小程序操作。

校园卡由微信显示动态码和充值页。入口需要在各自设备上配置，布局识别只在部分微信版本和屏幕上验证过。应用不代填金额或确认付款。配置方法和可选权限见[隐私与校园服务](docs/privacy.md)。

## 从源码构建 Android 版

准备 JDK 21、Android SDK Platform 37.1 和 Android 构建工具。设置 JAVA_HOME、ANDROID_HOME，按自己的环境阅读并接受所需 SDK 许可。Gradle Wrapper 使用 9.9.3。第一次构建需要下载依赖。

~~~sh
./gradlew --no-configuration-cache :androidApp:assembleDebug
~~~

安装包在 androidApp/build/outputs/apk/debug/。常见安卓手机选择 arm64-v8a。调试包使用开发者本机的调试签名，只适合开发测试。已有同包名应用时请先核对签名并备份。卸载会清除数据和设备密钥。

正式构建使用 :androidApp:assembleRelease。默认生成未签名包。若要签名，将自己的 release.p12 和只含密码的 pass 放在仓库外的私有目录，设置环境变量 TIMETABLE_SIGNING_DIR 指向该目录。别名为 campus，密钥和密钥库使用相同密码。保管好签名以便后续升级。仓库不提供作者的密钥，也不自动连接旧版更新源。

## 验证

~~~sh
./gradlew --no-configuration-cache :androidApp:testDebugUnitTest :shared:verifyTimetableImport :shared:verifyCourseSync :androidApp:lintDebug
bash tools/test-rules.sh
python3 tools/check-navigation.py
~~~

隔离测试包用 -Pqa :androidApp:assembleDebug 单独构建，包名以 .qa 结尾，移除联网权限。它会重置自己的测试数据。仅在测试设备安装该包后运行下列命令。公开版使用临时生成的文字图测试本机 OCR 推理。

~~~sh
adb shell am instrument -w cn.local.jiaxing.timetable.qa/cn.local.jxda.assistant.VerificationRunner
~~~

## 范围与许可

主要维护嘉兴大学 Android 合并版。iosApp 是早期界面外壳，supabase 是可选的课程同步数据库开发样例，默认不部署。共享代码保留其他平台和厦门理工学院的部分适配，未在此版本完成这些平台的端到端验证。仓库不含个人账号、签名、会话、手机备份、学校验证码样本或私人对话。

代码沿用 [Apache License 2.0](LICENSE)。上游版权和改动见 [NOTICE](NOTICE)，依赖及模型各自适用其许可证，见[第三方说明](THIRD_PARTY_NOTICES.md)。提交问题时仅附脱敏复现步骤和版本，勿上传密码、票据、付款码、成绩或完整日志。
