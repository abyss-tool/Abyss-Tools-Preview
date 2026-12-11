import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
}

// ARC-013 §5.3 / ADR-013-B：外观背景层 —— 纯 JVM 内核（契约 / StackBlurKernel /
// 灰度化，零 Android 依赖，可 CI 零 Android 单测）+ Android 侧薄实现
// （解码 / 缓存 / AppearanceBackdrop 渲染层，Bitmap 隔离在管线内）。
// SDK 整组红线（ADR-003）：与全仓同钉 minSdk 26 / compileSdk 37，不单独升降。
android {
    namespace = "com.abyss.tools.core.appearance"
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
    // 纯 Compose 基础件（Image / Box / CompositionLocal），不依赖设计系统 ——
    // 保持内核可测性与模块边界（模块纪律 1 同构：底层效果收口在本模块）。
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
