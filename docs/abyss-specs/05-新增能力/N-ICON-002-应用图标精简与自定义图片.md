# N-ICON-002 · 应用图标精简与自定义图片

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已批准（实现待落库）** ｜ 优先级：**P2** ｜ 里程碑：**M5** ｜ 承载形态：**新增能力** ｜ 基线：**v0.12.1 / versionCode 170** ｜ 编制日期：**2026-12-10**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-ICON-002` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力 |
| 当前状态 | 已批准（实现待落库；产品裁决：图标区只保留少女与隐匿模式，场景化自定义下线，新增自定义图片） |
| 优先级 / 里程碑 | P2 / M5 |
| 组织与基线 | 用户产品裁决（2026-12-10）；v0.12.1 / versionCode 170 |
| 标签 | 应用图标 · 快捷方式钉图标 · 档位精简 |

## 1. 目标与范围

产品裁决三连：**图标档位精简**（UI 只保留「少女」与隐匿模式）、**场景化自动切换下线**（触发包名自定义删除）、**自定义图片**（从相册选图钉为桌面图标）。范围覆盖 `LauncherIcon` 档位模型、设置页图标卡、`LauncherIconGateway` 消费链、场景化引擎删除面；同批落库 N-UI-003 R12（快捷工具编辑面板 v2，见该规格修订段）。

## 2. 现状锚点（v0.12.1 实测）

- `core/common/.../LauncherIcon.kt`：五档枚举（少女/少年/碧眼/绯眼/隐眼），`from()` 精确命中五值；
- `feature/settings/.../SettingsScreen.kt` `LauncherIconCard`：三列五档网格 + 场景化自动切换区（触发包名输入框 + 目标档 chip + 保存）+ 隐匿模式；
- `core/common/.../IconDisguisePolicy.kt` + `app/.../privilege/IconAutoSwitch.kt` + `UsageStatsForegroundSensor.pollOnce`：场景化引擎三件；
- `AbyssApplication`：reconcile 自愈 + 传感器 start。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 图标档位精简：设置页图标卡选择网格只保留「少女」档；少年/碧眼/绯眼/隐眼四档从 UI 下线。manifest 五个 activity-alias **全部保留**（升级安全网：曾显式切换旧档的用户升级后桌面图标不消失），`LauncherIcon` 枚举保留全部条目（gateway 互斥启停的单一事实源），新增 `selectable` 标记（仅 `GIRL` 为 true）。 |
| FR-002 | 旧档迁移：`LauncherIcon.from()` 对 legacy 存储值（"boy"/"cyan"/"red"/"blue"）fail-closed 回退 `GIRL`（不写回）；`AbyssApplication` 自愈线程在 `reconcile` 后检测 `current()` 非 selectable 档 → `apply(DEFAULT)`，失败静默不阻断启动。 |
| FR-003 | 场景化自动切换整体下线：`IconDisguisePolicy` / `IconAutoSwitch` / `IconDisguisePolicyTest` 删除；`UsageStatsForegroundSensor` 删除轮询线程与 `hasUsageAccess`，保留 `latestForeground` 拉取式接口（`DeviceTelemetrySampler` 消费）；`icon_auto_switch_enabled` / `icon_auto_switch_packages` / `icon_auto_switch_target` 三键位随 UI 一并删除（存量值不再被读）。 |
| FR-004 | 自定义图片：系统选图器（`OpenDocument` image/*，SAF 免权限，与背景选图同款纪律）→ 解码按最长边 ≤512px 采样 → 居中裁方（纯 JVM 数学 `AdaptiveIconCrop` 可单测）→ PNG 落盘 `filesDir/custom_launcher_icon.png` → 全部别名 DISABLED + `ShortcutManager.requestPinShortcut`（`Icon.createWithAdaptiveBitmap`，固定 shortcut id `abyss.custom.icon`，intent 显式直指 `MainActivity`）钉到桌面；确认对话框先行（影响 + 恢复路径告知，与隐匿双确认同纪律）。 |
| FR-005 | 恢复链路不变：`abyss://restore` 深链 / 隐匿开关关闭 / 点「少女」三入口均恢复默认档并清除自定义偏好（`icon_custom_mode`）；桌面已钉的自定义图标由用户长按手动删除，应用不静默移除（UI 诚实告知）。 |
| FR-006 | 桌面支持探测：`isRequestPinShortcutSupported` 为 false 的桌面，自定义项保留可见但点击给人话回执（不做假可用）；选图取消保持安静（与背景选图同款纪律）。 |
| FR-007 | 隐匿模式行为零改动：双确认、深链恢复、`RestoreGatePolicy` 闸门全部保留；自定义模式与隐匿共享「全部别名 DISABLED」底层态，恢复入口三路共用。 |

## 4. 契约与接口

- `LauncherIcon` 枚举新增 `selectable: Boolean` 构造参数（默认 true，`GIRL` 为唯一 true 档）；存量五条目 / `storageValue` / `aliasComponent` 零改动（AC-001 唯一性不回退）。
- 新增 `core/common/.../AdaptiveIconCrop.kt`（纯 JVM）：`sampleSize(srcW, srcH, maxDim)` 与 `cropRect(srcW, srcH)` 居中裁方数学，零 Android 依赖可单测。
- 新增 `feature/settings/.../CustomIconPinner.kt`（Android 侧）：解码采样裁方落盘、读取已存图、`requestPin`（ShortcutManager 接线）；UI 侧 `SettingsRepository` 新增 `iconCustomMode: Boolean`（键 `icon_custom_mode`，用户意图标记 —— 真值仍以 gateway 组件态为准）。
- 快捷方式 intent：`Intent(ACTION_MAIN)` 显式 `ComponentName(pkg, "$pkg.MainActivity")` —— 快捷方式经系统侧拉起，非导出 Activity 可达；别名不可用（自定义态下别名全 DISABLED）。

## 5. 失败语义与边界

- 选图解码失败 / 落盘失败 → 人话回执，不动图标态；钉图请求失败 → 人话回执，别名态不回滚（恢复路径仍在）。
- `requestPinShortcut` 系统确认弹窗被用户取消 → 桌面处于隐匿态（无新图标），恢复路径三入口可达 —— UI 文案先行告知，不做不可达状态。
- 范围外：不做图标编辑器（裁剪策略固定居中方裁满铺，边缘随桌面蒙版裁切）；不新增权限；不删 manifest 别名；不做快捷方式的静默移除 / 更新（换图 = 重新钉，桌面图标缓存由系统自理）。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 纯 JVM：`from("girl")` 命中 `GIRL`，legacy 四值（boy/cyan/red/blue）与未知值回退 `GIRL`；`selectable` 档唯一（GIRL）；`storageValue` / `aliasComponent` 两两唯一（五条目保留）。 |
| AC-002 | 纯 JVM：`AdaptiveIconCrop` 横图 / 竖图 / 方图三态居中裁方正确；采样上限 ≤512。 |
| AC-003 | 静态：全仓代码无 `IconDisguisePolicy` / `IconAutoSwitch` / `icon_auto_switch_*` 残留（规格与历史 release notes 除外）。 |
| AC-004 | 真机：自定义全流程（选图 → 确认 → 桌面添加弹窗 → 自定义图标上屏，原图标隐藏）；恢复三入口回归（深链 / 隐匿开关 / 点少女）。 |
| AC-005 | CI：`Build & Test` + 全部 Python 门禁绿（ui_token_lint / ui_contrast_lint / 文案预算零新增豁免）。 |

## 7. 依赖与风险

**依赖**

- `N-ICON-001`（隐匿模式 / 深链恢复 / `RestoreGatePolicy`）、`FEAT-036`（alias 机制与 reconcile 自愈）。

**风险**

- 各桌面 `requestPinShortcut` 支持与图标缓存差异 → FR-006 探测 + 人话回执；换图后旧图标可能残留缓存，重新钉或等系统刷新（诚实回执）。
- ShortcutManager 图标经 adaptive 蒙版裁边 → 裁剪策略固定方裁满铺（业界通行），不做逐像素预览承诺。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-10 | 用户产品裁决新建：图标区精简至少女 + 隐匿（FR-001/002）、场景化自定义下线（FR-003）、自定义图片钉图标（FR-004~006）；同批 N-UI-003 R12（快捷工具编辑面板 v2）、FEAT-036 0.4 / N-ICON-001 1.2 / N-ACC-001 表述同步。 |
