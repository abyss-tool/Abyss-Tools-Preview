import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
}

// N-WP-008 M0（ADR-019 提案）· wallpaper-bridge-v1 —— 系统壁纸层映射：
// 纯 JVM 契约/决策内核（WallpaperSource 六态 / WallpaperCaps / 决策树
// resolveWallpaperSource + P-02 后处理 / 错误码 / scrim 映射，可 CI 零
// Android 单测，ARC-008 边界与 :core:appearance 同款纪律）+ Android 薄实现
// （T0 结构自检 TransparencyProbe / T1 WallpaperColorsMonitor / 窗口 flag
// 同步 WallpaperWindowController）。
// M0 只交付 T0 透传 + T1 语义色；T2 位图镜像（SystemWallpaperReadGateway
// 实现）待 M0-pre 探针证据 + ADR-019 批准（M1），本模块仅落契约签名
// （§6.2，FR008-EXEMPT-02 对外 Snapshot 输出口径，M0 无实现零命中面）。
// SDK 整组红线（ADR-003）：与全仓同钉 minSdk 26 / compileSdk 37，不单独升降。
android {
    namespace = "com.abyss.tools.core.wallpaperbridge"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // 纯 Compose 基础件（rememberWallpaperBridgeState / Local*），不依赖
    // 设计系统 —— 与 :core:appearance 同款模块边界纪律。
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    // N-WP-008 补丁（失灵时不灵）：rememberWallpaperBridgeState 的 ON_RESUME
    // 重探需要 LifecycleEventObserver —— 传递依赖不承诺编译类路径，显式自持
    //（designsystem core-ktx 同款纪律）。
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
