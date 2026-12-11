// 系统控制中心（v0.8.0）—— Shizuku 系统级通道的深度利用（显示/电源/授权总管）
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
    // N-POL-001：abyss-policy-v1 模板契约（kotlinx-serialization 严格解析，
    // 与 feature:blueprint 的 BlueprintStore 同构用法）
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.abyss.tools.feature.syspower"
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
    implementation(project(":core:shell"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // 纪律：只用 material-icons-core 已有图标（ArrowBack/Warning/MoreVert），不引 extended。
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    // N-POL-001：VerifiedAction 执行语义需要协程测试（runTest 虚拟时钟）
    testImplementation(libs.kotlinx.coroutines.test)
}
