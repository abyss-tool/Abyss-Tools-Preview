pluginManagement {
    repositories {
        // NIA（android/nowinandroid）同款纪律原本在此对 google() 做 group
        // 过滤；AGP 9.1.1（M3E 改版 U0）的插件类路径含 Google Maven 独有的
        // 再分发构件（org.ow2.asm:asm 9.9 / org.jetbrains.kotlin:kotlin-stdlib
        // 2.2.21 / org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm 1.9.0，
        // CI run #427 实证 Central / Plugin Portal 均无），过滤导致插件解析
        // 失败 —— 故插件解析层放开 google()；下方 dependencyResolutionManagement
        // 的项目依赖纪律保持不动（业务依赖仍只认 Google 系 group）。
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

// NIA 同款前置检查：JDK 不满足直接给人话报错，而不是等 AGP 在配置中期
// 抛晦涩异常（本仓 JDK 17 起步，与 CI setup-java 对齐）。
check(JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_17)) {
    "Abyss Tools requires JDK 17+ (current: ${JavaVersion.current()}). " +
        "Set JAVA_HOME to a JDK 17+ installation. CI reference: .github/workflows/ci.yml (setup-java temurin 17)."
}

rootProject.name = "abyss-tools"

// ── 模块地图 ─────────────────────────────────────────────────────────────
// :app                     主壳：导航图、液态玻璃底栏、服务装配（手动 DI）
// :vendor:backdrop         液态玻璃底层（Kyant0/AndroidLiquidGlass vendored，Apache-2.0）
// :core:common             纯 Kotlin：SemVer / UiState / 工具目录 / 渠道常量
// :core:designsystem       M3 主题 + 液态玻璃组件库（GlassSurface / 玻璃底栏）
// :core:appearance         外观背景层（ARC-013：契约 / StackBlurKernel 纯 JVM 内核 + 解码缓存 / AppearanceBackdrop）
// :core:update             补丁更新引擎（version.json/patches.json 客户端 + 补丁应用）
// :core:plugin             插件框架（仓库索引拉取 / 安装器 / 插件补丁通道）
// :core:shell              Shizuku 执行层（伪装四件套 / 内置工具的 adb shell 通道）
// :core:preview            文件预览库（N-FPV：离线只读预览内核，任何 Uri 都能打开一个页面）
// :plugin-sdk:plugin-api   插件契约（宿主 ↔ 插件共享，含 manifest schema）
// :feature:dashboard       仪表盘
// :feature:navhub          导航（分类工具目录，第一类 = 插件）
// :feature:plugins         插件中心 + 插件详情（安装 AP 框架）
// :feature:disguise        伪装四件套（机型 / 电量 / 信号 / 定位，Shizuku 免 Root）
// :feature:onboarding      首启新手引导（权限申请一站式）
// :feature:settings        设置（含补丁更新入口）
include(":app")
include(":vendor:backdrop")
include(":core:common")
include(":core:designsystem")
include(":core:appearance") // ARC-013：外观背景层（自定义背景 + 静态预模糊，纯 JVM 内核 + Android 薄实现）
include(":core:wallpaper-bridge") // N-WP-008 M0：系统壁纸层映射（T0 透传 + T1 语义色；T2 待探针 + ADR-019，M1）
include(":core:update")
include(":core:plugin")
include(":core:shell")
include(":core:preview")
include(":core:linux-runtime")
include(":plugin-sdk:plugin-api")
include(":feature:dashboard")
include(":feature:navhub")
include(":feature:plugins")
include(":feature:disguise")
include(":feature:onboarding")
include(":feature:settings")
include(":feature:appmgr")      // 应用管理器（列表 / 冻结 / 隐藏 / 提取 APK / 强停）
include(":feature:shizukukit")  // Shizuku 工具箱（appops / settings / dumpsys 指令面板）
include(":feature:qrcraft")     // 二维码工坊（ZXing 生成 / 相册解析）
include(":feature:blueprint")   // 任务蓝图 + 自动化编排（JSON 步骤链 + 定时调度）
include(":feature:island")      // 灵动岛与悬浮球（WindowManager overlay）
include(":feature:wallpaper")   // 动态壁纸（WallpaperService 液态玻璃光斑引擎）
// ── v0.8.0 大内置化：原六个重型插件 + 新能力全部内置主壳 ──────────────
include(":feature:terminal")    // 内置终端（Shizuku adb shell 真实执行 + 指令历史）
include(":feature:scriptlab")   // 脚本实验室（Shell/Python 编辑 → Shizuku 执行 + 脚本库）
include(":feature:sandbox")     // 隔离空间（多用户引擎：免 Root 双开 / pm install --user）
include(":feature:media")       // 媒体实验室（MediaExtractor/MediaMuxer 无重编码处理）
include(":feature:netaudit")    // 流量审计（dumpsys netstats 应用维度画像）
include(":feature:backup")      // 备份迁移（APK 库 + zip 导出 + 防护恢复）
include(":feature:syspower")    // 系统控制中心（授权总管 AppOps + pm grant/revoke + 显示/电源）
include(":feature:widgets")     // 组件工坊（黑洞动态时钟桌面组件 + 实时预览）
include(":feature:privacyguard") // 隐私守卫（N-PRV-001：FLAG_SECURE 防截屏 + appops 时序监控）
include(":feature:battery")        // 电池与性能（N-BAT-001：耗电排行 / 后台收编 / 内存信息）
include(":feature:guard")       // 深渊护盾（病毒拦截 / 锁机自救：音量键快捷触发 + 应急处置 + 自保护）
// N-BG-001 §3.2（第 33 / 34 个模块）：自定义动态背景族 ——
//   background = SAF 导入 / DC-014 清单 / poster / 播放面 / 采样面 / 系统壁纸桥
//   interactive = .mpkg 本地解包（N-BG-005）+ 四类轻量互动（TOUCH / GYRO / TIME / POWER）
include(":feature:background")     // 动态背景（N-BG-001~004：双平面播放 / 采样解耦 / 系统壁纸）
include(":feature:interactive")    // 互动壁纸（N-BG-005：.mpkg 解包 + 轻量互动引擎）
// N-DL-001（第 35 个模块）：多线程下载器 —— 纯 JVM 引擎内核（探测 / 块表 /
//   控制文件 / 分级重试 / 三级校验）+ HttpURLConnection 传输 + 前台服务 + 任务页
include(":feature:downloader")     // 多线程下载器（N-DL-001：Range 分块 / 双文件持久化 / 完成断言）
