# 第三方说明

- 主体基于 [ShiGuangSchedule](https://github.com/ShiGuangSchedule/shiguangschedule)，按 Apache-2.0 分发，保留原作者署名。改动范围见 [NOTICE](NOTICE)。
- 学校适配器参考 [shiguang_warehouse](https://github.com/ShiGuangSchedule/shiguang_warehouse)，保留 [MIT 许可](licenses/warehouse-MIT.txt)。
- jsoup 用于解析网页，许可随 androidApp/libs 下的 JAR 提供。JSON-java 仅用于测试。
- OCR 使用 ddddocr 1.5.6 的现成模型及字符表。模型信息见 androidApp/src/main/assets/captcha-model.json。模型和 ONNX Runtime 的许可位于同目录下的 model-licenses。其他依赖以 gradle/libs.versions.toml 和构建实际解析版本为准。
- Android、Google ML Kit、微信、学校及其他服务各自适用其条款。代码许可不授予商标、校徽、账户、内容或第三方服务的使用权。
