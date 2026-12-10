# Android 本机 OCR 依赖

## 0.7.4 手机专用验证码模型

- [sml2h3/ddddocr](https://github.com/sml2h3/ddddocr)，MIT。使用 1.5.6 安装包内的 `common.onnx` 预训练模型及对应 8210 项字符表；没有自行训练模型。模型及 MIT 许可现随源码、APK 打包。原始 Git blob SHA 为 `3f215d86742d5bbc6269939befddcf175a36b041`，已与上游仓库文件元数据核对一致；SHA-256 见 `assets/captcha-model.json`。
- [Microsoft ONNX Runtime](https://github.com/microsoft/onnxruntime)，MIT；Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`。手机 CPU 本地推理，不上传验证码图像或学校凭据。Android 示例用于集成参考，应用的图像预处理及 CTC 解码为本项目适配实现。
- ddddocr 作为首选；不符合学校四位字母数字格式或模型异常时，原 ML Kit Latin 识别仍作为后备。
- 公开版用临时生成的测试图检查本机推理，不附带学校验证码样本。

- `com.google.mlkit:text-recognition-chinese:16.0.1`，来源 Google Maven。采用随 APK 打包的模型，不需要手机再下载模型。SDK 与模型适用 [ML Kit 条款](https://developers.google.com/ml-kit/terms)，不是将整个 SDK 声称为 Apache/MIT 开源；未反编译、复制其实现或提取模型源码。
- [官方集成文档](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)说明图像识别在设备内处理。SDK 本身有运行指标功能，0.7 正式版需要 INTERNET/ACCESS_NETWORK_STATE 以访问平台，WorkManager 使用 WAKE_LOCK；旧版无网络的说明仅适用于历史 OCR 包。0.7 QA 包移除 INTERNET。构建会核对存储权限未被引入。
- 构建使用 Google Maven 的 Android Gradle Plugin 9.2.1，以及正常 Maven Central 传递依赖。Google/AndroidX 依赖保存在本地构建缓存，源码包不包含这些库或 ML Kit 模型副本；上述 ddddocr 模型、字符表及许可证会随源码包分发。ONNX Runtime 的 MIT 许可另存于 `assets/onnxruntime-LICENSE.txt`。
- Android MediaProjection 使用标准逐次授权流程，不保存授权 Intent，不创建持久截屏凭据；系统撤销、锁屏或退出授权页面时释放捕获。

本项目独立编写截图边界、活动规则和状态处理；调用正常公开 SDK API，不复制其他抢课项目代码。

## 0.7 新增依赖与设计参考

- `androidx.work:work-runtime:2.12.0`，官方 Google Maven / AndroidX，Apache-2.0；用于唯一后台任务及有界重试。
- 参考 Android 官方 WorkManager 示例及 ntfy Android 的断网恢复修复；未复制第三方项目源码。来源与取舍详见 `../docs/REBUILD-20261027.md`。
- Latin ML Kit `com.google.mlkit:text-recognition:16.0.1` 用于本机验证码识别，适用 ML Kit 条款，成功率尚未实网校准。
