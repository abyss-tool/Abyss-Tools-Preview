// 电池与性能（N-BAT-001）—— 耗电排行 / 后台收编 / 内存信息；
// N-VIZ-001（M3）：设备健康时间线与本地遥测（DC-018，零网络）
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
        alias(libs.plugins.kotlin.compose)
    // N-VIZ-001：DC-018 abyss-telemetry-v1 样本契约（kotlinx-serialization
    // 严格解析，与 feature:syspower 的 DC-016/DC-017 用法同构）
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.abyss.tools.feature.battery"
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
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // N-VIZ-001：官方周期采样通道（零 FGS / 零 BOOT 注册，默认不 enqueue）
    implementation(libs.androidx.work.runtime.ktx)

    testImplementation(libs.junit)
    // N-VIZ-001：内核单测（聚合 / 清理 / 坏行 / 导出脱敏）协程测试钟
    testImplementation(libs.kotlinx.coroutines.test)
}
