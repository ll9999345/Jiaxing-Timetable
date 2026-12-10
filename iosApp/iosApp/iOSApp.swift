import SwiftUI

@main
struct iOSApp: App {
    init() {
        // 初始化共享层的 Koin 依赖注入，否则 Compose 首屏的 ViewModel 无法创建。
        IosKoinKt.initKoin()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
