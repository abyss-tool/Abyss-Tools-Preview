import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// N-BG-001 §3.2 · 动态背景模块（第 33 个 Gradle 模块）：
//  SAF 导入（静态图 / GIF / 视频）、资产库（DC-014 清单原子写）、
//  poster 抽帧、可见播放面（AnimatedPlaybackLayer 全速播放）、
//  玻璃采样面（BackdropSnapshotBridge ≤4 次/秒低频快照）、
//  通道 B 系统静态壁纸网关。
// 边界纪律（AGENTS.md 模块纪律）：
//  1) 零 com.kyant.backdrop.* 引用（R4：玻璃 API 归 core:designsystem/glass）；
//  2) 契约 / 策略 / 数学全部下沉 :core:common 纯 JVM（ARC-008）；
//  3) 不依赖 :core:designsystem —— 播放 / 采样模式经参数注入（AbyssRoot
//     单点 provide），模块自身只做渲染与搬运；
//  4) SDK 整组红线（ADR-003）：minSdk 26 / compileSdk 37，不单独升降。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.feature.background"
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
    api(project(":core:common"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
