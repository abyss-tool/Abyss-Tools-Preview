import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.tools.core.designsystem"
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

    // U4 收口（M3E 改版 §10.3）：EffectBadge 四态语义 golden（Robolectric）
    // —— Compose ui-test 需要 Android 资源可见（限定符 / 主题解析）。
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // 液态玻璃底层：api 暴露 —— 玻璃组件签名引用 Backdrop/LayerBackdrop，
    // 消费方（:app / :feature-*）推断类型时需要该模块在编译类路径上。
    api(project(":vendor:backdrop"))

    // 玻璃管线探针（v0.7.8）：AbyssGlassSurface 效果链落 GlassProbe 里程碑
    implementation(project(":core:common"))

    // N-ANIM-001：CircularRevealHelper（ViewAnimationUtils）—— androidx.core
    // 显式化（Compose ui 传递依赖不承诺编译类路径，直接 import 需自持）。
    implementation(libs.androidx.core.ktx)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.material.icons.extended)

    // U4 收口（M3E 改版 §10.3）：四态语义 golden —— Robolectric（MIT）为
    // 测试源集专用依赖，不进运行时类路径（ARC-006「无新增外部依赖」指
    // 运行时；测试基建在方案 §10.3 明文授权）。
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
}
