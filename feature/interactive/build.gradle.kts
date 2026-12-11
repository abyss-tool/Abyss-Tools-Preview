import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// N-BG-005 §3.2 · 互动壁纸模块（第 34 个 Gradle 模块）：
//  `.mpkg` 本地解包（平台 ZipFile + MpkgContract 解压炸弹防护）、
//  scene.json fail-closed 解析、四类轻量互动（TOUCH / GYRO / TIME_OF_DAY /
//  POWER_STATE；AUDIO 明确不做，N-BG-005 FR-008）。
// 边界纪律（ADR-015 D-8 / D-9）：
//  1) 依赖方向 :feature:interactive → :core:common 与 :feature:background，
//     不反向；零 com.kyant.backdrop.* 引用（R4）；
//  2) 零第三方解包 / 媒体 / 渲染 / 传感器库（平台 ZipFile / SensorManager）；
//  3) 不执行 .mpkg 内脚本 / so / dex / html 条目 —— 只取白名单媒体 +
//     scene.json（fail-closed，脚本条目直接拒收）；
//  4) SDK 整组红线（ADR-003）：minSdk 26 / compileSdk 37，不单独升降。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.feature.interactive"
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
    api(project(":feature:background"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
