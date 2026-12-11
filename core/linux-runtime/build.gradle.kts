import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// :core:linux-runtime —— Linux 运行时契约副本 + 主壳侧 Android 客户端 / 中介入口。
//
// 为什么独立成模块：
//  1. 契约里的 AIDL 只能在 Android library 模块编译，而 core:plugin 按纪律必须保持
//     纯 JVM（AGENTS.md 模块纪律 5）—— 策略（grant / 四重校验 / 会话账本）留在
//     core:plugin，Binder 接线集中在这一处；
//  2. 本模块 src/main/aidl 是本仓 AIDL 的唯一落点（tools/lang_budget.py 已把 .aidl
//     登记为独立语言并限定该目录）—— 新增 AIDL 文件必须放在这里，不许散落。
//
// 契约副本纪律：com.abyss.plugin.linux.runtime 包下的 AIDL 与 Parcelable 数据类逐字
// 镜像 abyss-plugin-linux 的 runtime-api / app（字段名、类型、顺序都不得改动 ——
// Parcelize 按主构造函数顺序读写，顺序不一致即跨进程数据错位）。插件侧契约升级时
// 必须同步本模块。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.parcelize)
}

android {
    namespace = "com.abyss.tools.core.linuxruntime"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core:plugin"))
    implementation(project(":core:common"))
    implementation(project(":plugin-sdk:plugin-api"))

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
