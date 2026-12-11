import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 与 feature:disguise 模板同构，差异：
//  1) 不依赖 core:shell —— 壁纸纯本地渲染（Compose Canvas 光斑 +
//     SharedPreferences），无 Shizuku / shell 诉求；
//  2) N-WP-002：应用内壁纸自渲染（InAppWallpaperLayer 可见面 +
//     WallpaperGlassBridge 玻璃采样面），系统动态壁纸服务已移除，
//     模块 manifest 零组件声明；
//  3) testImplementation junit —— WallpaperScene 建场 / 漂移几何 /
//     渲染裁决纯 JVM 单测（drawFrame 的 android.graphics 部分由真机
//     肉眼验收，不进单测）。
plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.feature.wallpaper"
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
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // 纪律：只用 material-icons-core 已有图标（ArrowBack / Check），
    // 其余图标经 core:designsystem 的 AbyssIcons（icons-extended 由
    // designsystem 自持，本模块零直接依赖）。
    implementation(libs.compose.material.icons.core)
    // N-WP-009 v3：相册选图 / 选视频（Photo Picker —— 相册临时授权 URI
    // 导入即拷贝进私有目录，与 feature:settings 同款依赖）。
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
