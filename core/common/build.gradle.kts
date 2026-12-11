import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    // DC-014 · abyss-background-v1：JSON 沿用仓内既有解析方式
    // （kotlinx.serialization，与 core:update 同款版本目录坐标，非新增依赖）。
    alias(libs.plugins.kotlin.serialization)
}

// 纯 Kotlin（无 Android 依赖）：可被 Android 模块与 JVM 测试直接消费
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.eddsa)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
