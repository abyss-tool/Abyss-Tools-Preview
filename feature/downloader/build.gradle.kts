import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 多线程下载器（N-DL-001）—— 与 feature:blueprint 模板同构，差异：
//  1) 纯 JVM 引擎内核（engine/ 包，零 Android import）+ Android 传输 /
//     前台服务 / Compose 页面三层 —— ARC-008 纯 JVM 边界的 feature 侧
//     落法（同 NetStatsParser 先例）；
//  2) kotlinx-serialization-json：控制文件 abyssdl-v1 持久化（tmp →
//     fsync → rename 原子替换，N-DL-001 FR-004）；
//  3) testImplementation 含 kotlinx-coroutines-test（引擎端到端语义：
//     退避 delay / 取消 / 续传用 runTest 虚拟时钟覆盖）。
plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
        alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.abyss.tools.feature.downloader"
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

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // 纪律：只用 material-icons-core 已有图标（ArrowBack / Add / Close）；
    // 动作图标经 AbyssIcons（designsystem 映射层）取用，不引 extended。
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // 控制文件 abyssdl-v1 JSON 持久化（downloads/*.abyssdl.json）
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    // 引擎语义单测：runTest 虚拟时钟（退避 / 取消 / 续传）
    testImplementation(libs.kotlinx.coroutines.test)
}
