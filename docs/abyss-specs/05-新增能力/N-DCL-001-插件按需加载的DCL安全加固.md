# N-DCL-001 · 插件按需加载的 DCL 安全加固

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**部分落地（v0.12：静态门禁先行）** ｜ 优先级：**P1** ｜ 里程碑：**M3** ｜ 承载形态：**框架加固** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-DCL-001` |
| 所属域 | 新增能力 |
| 承载形态 | 框架加固（`:core:plugin` + `plugin-sdk` + 静态门禁） |
| 当前状态 | 部分落地（v0.12：静态门禁先行）：`tools/dcl_guard.py` 五类坏写法红线（R1~R5）+ 7 例自测已接入 local_gate [13/14] 与 CI；DexClassLoader 加载实现本体待 `N-PLG-001` 落地时按本规格 FR 执行 |
| 优先级 / 里程碑 | P1 / M3 |
| 标签 | 动态代码加载 · DCL · 静态门禁 · fail-closed |
| 关联规格 | `N-PLG-001`（DexClassLoader 进程内插件加载，硬前置对象）、`N-PLG-002` / `N-PLG-003`、`SEC-005`（插件资产 fail-closed）、`SEC-011`（可执行内容信任边界）、`DC-015`（脚本通道同等安全等级）、`PLG-002`（plugin.json v1） |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-DCL-001-插件按需加载的DCL安全加固.md` |

---

## 1. 目标与范围

为既有规划项 `N-PLG-001`（DexClassLoader 进程内插件加载）补**安全前置规格**；把 Android 官方 DCL 缓解措施变成可验收门禁，避免「先加载后补安全」。

范围外：不改变侧载分发模式本身；本规格只钉死加载前的信任与校验链。

## 2. 现状锚点

v0.12 已落地（静态门禁先行，主仓实测）：

- `tools/dcl_guard.py`：五类坏写法红线（全部 fail-closed）——
  - R1 构造点越权：`DexClassLoader` / `PathClassLoader` 构造只允许出现在 `core/plugin/**`，`app` / `feature` 一律拒绝；
  - R2 缺完整性校验：构造点所在文件必须同时出现摘要校验词（sha256 / digest）与签名校验词（minisig / signature / verify）；
  - R3 外部存储：构造点所在文件出现 `/sdcard`、`getExternalStorageDirectory` 等外部存储引用即拒；
  - R4 远程资产：构造点所在文件出现以 `.jar` / `.dex` / `.apk` 结尾的 http(s) URL 字面量即拒（禁止从 URL 直接加载远程 dex —— Play 政策红线）；
  - R5 缺内部存储断言：构造点所在文件必须出现 canonical / filesDir / dataDir 之一（路径穿越断言的最低证据）；
- 自测 7 例（五类坏写法各 1 例必须被拒 + 合法写法放行）全绿；已接入 `tools/local_gate.sh` [13/14] 与 CI；判定在掩码文本上做（KDoc / 注释不算构造点）。

待落地（随 `N-PLG-001`）：

- DexClassLoader 加载实现本体：FR-001~FR-006 / FR-008 的运行时校验链。

既有锚点（规划依据）：`plugin-sdk/plugin-api/PluginContract.kt`（`HOST_API_VERSION=2`）、`PluginManifest.kt`、`PluginAbiSnapshotTest.kt`、`core/plugin/ChannelPolicy.kt`、`core/plugin/PluginInstaller.kt`、`core/plugin/PluginBroker.kt`、`docs/PLUGIN_SDK.md`「v0.2 预告（宿主桥）」、`docs/SECURITY.md` 插件链路。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 只加载**同签名**且经 `ChannelPolicy` 白名单校验的插件；禁止从 URL 直接加载远程 dex / jar。 |
| FR-002 | 插件代码落 `filesDir/plugins/<id>/`（应用内部存储），禁止外部存储 / 共享目录；canonical 路径断言防穿越。 |
| FR-003 | 加载前用 SHA-256 校验文件完整性，期望哈希与清单一起验签并安全保存（内部存储），不符即删除并拒绝加载。 |
| FR-004 | 加载前校验 `minHost` / ABI 快照 / 能力声明；`minHost=2` 插件在 v1 宿主 fail-closed 并提示升级。 |
| FR-005 | 插件运行于受限 `ClassLoader` 父委托 + 能力白名单（`PluginBroker` 四重校验 + `SessionGrant`），不得直接拿 `Context` 或宿主 `ServiceRegistry`。 |
| FR-006 | 提供「卸载并清目录」，卸载后类不可再被引用；加载失败不残留半初始化状态。 |
| FR-007 | 新增静态门禁 `dcl_guard.py`：扫描 `DexClassLoader` / `PathClassLoader` 构造点，缺签名校验 / 摘要校验 / 内部存储断言即 CI 失败。 |
| FR-008 | 文档明确：侧载分发不等于可以放松 DCL；若未来上架 Play，远程加载代码将直接触发政策风险。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

- 扩展 `plugin.json v2` 增加可选 `codeAsset{sha256,sizeBytes,abiSnapshot}`，v1 解析器天然兼容（可选字段）；
- `SEC-011` 登记可执行内容信任边界（dex 通道门禁归属本规格 + `dcl_guard.py`）；
- 运行时校验链前置到 `PluginInstaller`，`PluginBroker` 四重校验 + `SessionGrant` 不变；
- `dcl_guard.py` 接入 local_gate [13/14] 与 CI（已落地）。

## 5. 失败语义与边界

- 缺签名 / 摘要不符 / 路径穿越 / ABI 不匹配 / `minHost` 不满足 / 能力未绑定 → 拒绝加载并给出人话错误；绝不「加载后运行看看」。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 篡改 dex 一字节即拒且零类加载。 |
| AC-002 | 外部存储路径构造被 canonical 断言拒绝。 |
| AC-003 | `minHost` 不满足时提示升级宿主而非崩溃。 |
| AC-004 | 卸载后反射查找插件类返回 `ClassNotFound`。 |
| AC-005 | `dcl_guard.py` 对 5 类坏写法各 1 例全部拦截（自测 7 例全绿，已落地）。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `N-PLG-001/002/003` 的硬前置（本规格先于加载实现落地）。

**风险**

- 与 `N-SCR-001` 共享「可执行内容同等安全等级」原则，但脚本与 dex 分属不同通道，不得互相绕过；
- 门禁先行、实现未至期间，`dcl_guard.py` 以「零构造点即通过」的口径守住仓库（当前主仓无 DCL 构造点）。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.8 创建并同步登记 v0.12 静态门禁先行落地：`dcl_guard.py` 五类坏写法红线 + 7 例自测接入 local_gate [13/14] 与 CI；加载实现本体待 `N-PLG-001`。 |
