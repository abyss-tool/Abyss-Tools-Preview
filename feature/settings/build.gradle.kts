import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.feature.settings"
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
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:appearance")) // ARC-013 / FEAT-044：背景与模糊设置卡（契约 + AppearanceBackdrop 预览 + 私有缓存）
    // N-BG-001 FR-009（第 33 / 34 个模块）：动态背景设置卡（SAF 导入 / 采样
    // 策略 / 播放列表 / GYRO 开关 / 系统壁纸；feature 不反向依赖 app）。
    implementation(project(":feature:background")) // DC-014 清单 / 导入网关 / poster
    implementation(project(":feature:interactive")) // N-BG-005：.mpkg 解包器
    // N-WP-002：扫描件图片壁纸应用接线（InAppWallpaperController 让位协调 ——
    // 设静态图片壁纸时关闭应用内动态壁纸，替换语义单点裁决）。
    implementation(project(":feature:wallpaper"))
    implementation(project(":core:wallpaper-bridge")) // N-WP-008 M0：LocalWallpaperThemeSnapshot（桥卡 T1 色点消费）
    implementation(project(":core:update"))
    implementation(project(":core:plugin"))
    // N-EXP-002：会话分区（统一会话日志 + 撤销中心 UI 消费 core:shell 的 SessionLog/SessionEvent）
    implementation(project(":core:shell"))
    implementation(project(":plugin-sdk:plugin-api"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    // ARC-013 / D-5：SAF 图片选择（OpenDocument launcher，无存储权限）
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
}
