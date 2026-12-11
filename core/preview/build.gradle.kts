import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// :core:preview —— 文件预览库（N-FPV-001）。
//
// 离线纪律（与 AGENTS.md 模块纪律 5 同构）：
//  1. 契约 / 路由 / 解析三层是纯 Kotlin，可被 JVM 单测直接消费；
//  2. 本模块不申请 INTERNET / ACCESS_NETWORK_STATE（AndroidManifest 为空）；
//  3. 依赖图里禁止 OkHttp / Retrofit / WebView 加载库 —— 运行时只有系统
//     WebView 的沙箱渲染（blockNetworkLoads + 全拦截）。
//  4. 零第三方解析库：Markdown / CSV / JSON / XML / YAML / xlsx / docx /
//     pptx / SVG / AXML 全部自研，grammar 编译进 dex。
// AGP 9 起内置 Kotlin 支持：android.library 自带 Kotlin 编译，
// 不再单独 apply kotlin.android（kotl.in/gradle/agp-built-in-kotlin）。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.core.preview"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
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
    // 玻璃壳与 M3 组件（业务 UI 禁止直接散落玻璃 API）
    implementation(project(":core:designsystem"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
