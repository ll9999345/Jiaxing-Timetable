package com.xingheyuzhuan.shiguangschedule

import com.xingheyuzhuan.shiguangschedule.data.di.SharedModule
import com.xingheyuzhuan.shiguangschedule.data.di.DataStoreModule
import com.xingheyuzhuan.shiguangschedule.data.di.DatabaseModule
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.Module
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single
import org.koin.plugin.module.dsl.startKoin

/**
 * iOS 独立入口的依赖注入配置。
 * Android 由 Application 启动 Koin；iOS 没有 Android Application，因此需要在 Swift App 启动时显式初始化。
 */
@Module(
    includes = [
        SharedModule::class,
        DatabaseModule::class,
        DataStoreModule::class,
        IosPlatformModule::class
    ]
)
@ComponentScan("com.xingheyuzhuan.shiguangschedule")
class IosAppModule

/** iOS 没有 Android Context，应用信息改为固定的本地版本值。 */
@Module
class IosPlatformModule {
    @Single
    @Named("AppVersionCode")
    fun provideAppVersionCode(): Int = 1

    @Single
    @Named("AppVersionName")
    fun provideAppVersionName(): String = "0.1.0"

    // MoreOptionsScreen 的 koinInject 在当前编译器版本中按未命名类型做静态校验，
    // 同时提供一个未命名别名，运行时仍优先使用上面的命名绑定。
    @Single
    fun provideDefaultAppVersionName(): String = "0.1.0"
}

@KoinApplication(modules = [IosAppModule::class])
class IosScheduleAppConfig

/** 供 iOSApp.swift 调用的启动函数。重复调用会被安全忽略。 */
fun initKoin() {
    startKoin<IosScheduleAppConfig>()
}
