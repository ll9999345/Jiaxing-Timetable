import com.android.build.api.variant.FilterConfiguration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.koin.compiler)
}

kotlin {
    jvmToolchain(21)
}

val xmutBuild = false
val qa = providers.gradleProperty("qa").isPresent
// Use the standard debug key. Only sign releases when the builder opts in.
val signingHome = providers.environmentVariable("TIMETABLE_SIGNING_DIR").orNull?.let { file(it) }

android {
    namespace = "com.xingheyuzhuan.shiguangschedule"
    compileSdk { version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = if (qa) "cn.local.jiaxing.timetable.qa" else "cn.local.jiaxing.timetable"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 35
        versionName = "1.3.7"
        if (xmutBuild) versionName = "0.1.0-xmut-preview"
        buildConfigField("boolean", "XMUT", xmutBuild.toString())
        manifestPlaceholders["campusLabel"] = if (qa) "课表验证" else "课表"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (qa) {
        sourceSets.getByName("main").java.directories.add("erkeQA/java")
        sourceSets.getByName("main").assets.directories.add("erkeQA/assets")
        sourceSets.getByName("debug").manifest.srcFile("erkeQA/AndroidManifest.xml")
    }
    signingConfigs {
        if (signingHome != null) create("campusLocal") {
            storeFile = signingHome.resolve("release.p12")
            storePassword = signingHome.resolve("pass").readText().trim()
            keyAlias = "campus"
            keyPassword = storePassword
        }
    }
    buildTypes {

        release {
            // Keep persisted WorkManager class names stable across migration and updates.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("campusLocal")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    splits {
        abi {
            isEnable = true
            exclude("mips", "mips64", "armeabi", "riscv64", "x86")
            isUniversalApk = true
            include("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("zh", "zh-rCN", "zh-rTW", "en")
    }
}

dependencies {
    implementation(files("libs/jsoup-1.23.2.jar"))
    testImplementation(files("test-libs/json-20250517.jar"))
    implementation(libs.onnx.android)
    implementation(libs.mlkit.chinese)
    implementation(libs.mlkit.latin)
    implementation(libs.androidx.work.core)
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.components.resources)
    implementation(libs.androidx.datastore.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.workmanager)
    implementation(libs.koin.compose)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.koin.annotations)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.compose.ui.tooling)
}

androidComponents {
    onVariants { variant ->
        val buildType = variant.buildType ?: ""
        val versionName = android.defaultConfig.versionName ?: ""

        variant.outputs.forEach { output ->
            val abiFilter = output.filters.find {
                it.filterType == FilterConfiguration.FilterType.ABI
            }?.identifier ?: "universal"

            // 动态设置输出的 APK 文件名
            output.outputFileName.set("jiaxing-schedule-v${versionName}-${abiFilter}-${buildType}.apk")
        }
    }
}
