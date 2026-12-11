# Linux 运行时能力中介（主壳侧）

本文说明主壳如何把 Linux 插件的运行时能力提供给全应用使用：中介如何工作、消费方插件看到什么接口、
终端如何选择后端、ShizuPosed 做了哪些检测，以及哪些内容尚未经过真机验证。

## 1. 结构

| 位置 | 职责 |
| --- | --- |
| `core/plugin`（纯 JVM） | `PluginBroker`、`CapabilityBinder`、`SessionGrantIssuer`（既有策略层）；新增 `LinuxSessionRegistry`（会话账本）、`LinuxRuntimeStatusReducer`（状态归约）、`LinuxErrors`（错误码映射） |
| `core/linux-runtime`（Android 库） | Linux 插件契约 AIDL 与 Parcelable 的主壳副本、`ILinuxRuntimeBroker`（主壳面向消费方的接口）、`LinuxRuntimeClient`、`LinuxRuntimeGateway`、`LinuxTerminalBackend` |
| `app` | `ServiceRegistry` 装配；导出服务 `LinuxRuntimeBrokerService`；清单登记 ShizuPosed 可见性与中介服务 |
| `feature/terminal` | Linux PTY 后端接入，后端选择与界面提示 |
| `feature/plugins` | 插件中心的 Linux 运行环境状态卡与 ShizuPosed 状态卡 |
| `core/shell` | `ShizuposedProbe` 与状态归约 |

## 2. 中介如何工作

1. **绑定**：`LinuxRuntimeClient` 用动作串 `com.abyss.tools.plugin.action.LINUX_RUNTIME` 加包名 `com.abyss.plugin.linux` 绑定插件的 `LinuxRuntimeService`。绑定前读取插件当前签名者的 SHA-256，与主壳钉死的发布者指纹比对，不一致直接拒绝，不发起绑定。未安装、插件进程未起、绑定超时、返回空绑定、Binder 死亡分别归约为「未安装」「未连接」，并回调上层回收会话。
2. **状态**：`LinuxRuntimeGateway.refresh()` 读取安装账本与插件首帧快照（`getRuntimeInfo()`），交给 `LinuxRuntimeStatusReducer` 归约成 `READY / DEGRADED / NOT_READY / NOT_RUNNING / NOT_INSTALLED`，只有 `READY` 才允许建立会话。归约结果是一个状态流，插件中心与终端共用。
3. **内部通道**：主壳自身功能用 `PluginBroker.getInternalSession()` 取得内部令牌（请求方标识形如 `internal:terminal`），再由网关向插件打开会话。
4. **消费方通道**：其它插件绑定主壳的 `LinuxRuntimeBrokerService`。主壳每个事务都用 Binder 调用方 uid 反查「包名 + 签名」，然后交给 `CapabilityBinder.getCapability()` 校验：能力必须是 `linux-runtime-v1`、调用方必须在消费方登记表内且对应插件已安装、签名必须等于发布者指纹、索引条目必须声明依赖该能力、依赖解析必须通过。任何一步失败都拒绝。
5. **签发与代理**：会话一律由主壳打开（插件只接受主壳调用 `openSession`）。打开后把会话 Binder 和一份 grant 交给调用方；grant 的 `callerPackage / callerSignerSha256` 写的是调用方身份（插件称之为会话 driver），因此消费方可以直接调用会话方法，插件逐次核对 Binder 身份与 grant。
6. **生命周期**：`LinuxSessionRegistry` 缓存每个会话的 grant，临近过期（默认提前 10 秒）自动续签：同一 `sessionId`、同一调用方身份、新 nonce。会话关闭、会话 Binder 死亡、运行时断连、主壳退出都会注销对应 grant；消费方通过 `registerCallback` 登记回调 Binder 后，其进程死亡时主壳回收它的会话。

## 3. 消费方插件看到的接口

绑定动作串 `com.abyss.tools.plugin.action.LINUX_RUNTIME_BROKER`，接口为 `ILinuxRuntimeBroker`：

| 方法 | 说明 |
| --- | --- |
| `RuntimeInfoData getRuntimeInfo()` | 运行环境首帧快照（版本、宿主 API、执行域、组件是否就绪、Shizuku 状态、自检结论） |
| `LinuxSessionBundleData openSession(SessionSpecData spec)` | 返回 `sessionId`、会话 Binder（`ILinuxSession`）和首个 grant |
| `SessionGrantData refreshGrant(String sessionId)` | 为同一会话续签 grant，只允许该会话的 driver |
| `void close(String sessionId)` | 关闭会话，只允许该会话的 driver |
| `void registerCallback(String sessionId, IBinder callback)` | 登记回调 Binder，消费方进程死亡时主壳回收会话 |

失败时抛出 `SecurityException` 或 `IllegalStateException`，消息格式为 `[E_XXX] 人话提示`，与 Linux 插件一致。

**与消费方现有客户端的差异**：应用构建器仓库的 `runtime-client` 目前只有纯 JVM 的 `GrantToken`、`RuntimeSnapshot` 与刷新策略，还没有 AIDL 和绑定代码。本主壳的接口形态以上表为准；消费方接入时需要补一层「绑定主壳中介 → 调用 `openSession` → 持有会话 Binder 与 grant → 过期前调用 `refreshGrant`」的适配。`GrantToken(sessionId, nonce, issuedAtEpochMs, expiryEpochMs)` 与 `SessionGrantData` 的同名字段一一对应，可以直接映射。

## 4. 终端后端选择

进入终端时，如果 Linux 插件已安装且运行环境为 `READY`，终端打开一条 PTY 会话（`openPtyFd`，列数与行数按控制台区域和字号估算），之后输入直接写入 PTY，输出按行回显，并提供「Ctrl-C 中断」「Ctrl-D EOF」「退出 Linux 会话」。以下情况回退到原有的内置 Shell（Shizuku 单命令执行），并在界面显示原因：

- Linux 插件未安装、未连接或未就绪；
- 当前宿主类型是 Shizuku（uid 2000），插件在该宿主下不提供 PTY；
- 打开 PTY 时插件返回错误。

界面顶部的状态条始终显示当前生效的后端；回退状态下可以点「重试」重新连接。

## 5. ShizuPosed

### 调研结论

来源：项目 README（https://github.com/Sharif-bot-cmd/ShizuPosed）与 XDA 发布帖（https://xdaforums.com/t/xposed-no-root-shizuposed-xposed-via-shizuku.4795160）。

- ShizuPosed 是免 root 的 Xposed 兼容框架，Apache-2.0 许可。它借助 Shizuku（shell uid 2000）启动 `app_process`，再把进程切换到目标应用的 uid，用 DexClassLoader 加载模块。Hook 在目标应用的 `Application.onCreate()` 之前生效，时机晚于 LSPosed（zygote 阶段），README 明确说明它不能直接替代 LSPosed。
- 运行条件：Android 10 及以上、ARM64、Shizuku 13.1.1 及以上，约需 200 MB 存储。管理器包名 `com.shizuposed.manager`；管理器内的隐藏功能会把包名改成随机名称，因此按包名检测在隐藏后会失效。
- 模块识别：扫描 APK 内的 `assets/xposed_init`（规范入口）、`assets/xposed_module`（旧格式）、`META-INF/xposed/module.prop`；作用域文件为 `assets/scope.list`；入口类继承 `io.github.libxposed.api.XposedModule` 或实现 `de.robv.android.xposed.IXposedHook*` 接口。
- 状态读取：管理器提供 authority 为 `com.shizuposed.manager.status` 的 ContentProvider；Android 11 及以上需要让该 provider 对主壳可见才能解析到。主壳在清单 `<queries>` 里用 `<package>` 声明整个管理器包可见，没有采用 `<provider>` 写法，因为该写法会与依赖库 Dhizuku-API 的 queries 声明在清单合并时冲突。这种写法是否足以让 provider 解析成功，尚未在真机验证。
- 版本号不一致：README 写 `XposedBridge.getXposedVersion()` 返回 101，XDA 帖写 100。两处来源不一致，主壳不依赖该值。
- 限制：不能 hook `system_server`、zygote、`:remote` 进程和已经在运行的进程；激活不是追溯性的。

### 主壳的实现

- 主壳自身没有任何 Hook 功能，因此**没有**把主壳声明为 Xposed 模块（未添加 `xposed_init`、模块元数据或作用域文件）。声明为模块而没有入口类和 Hook 逻辑，只会在管理器里留下一个无法生效的条目。
- `ShizuposedProbe` 做四项检测：管理器是否安装及版本、状态 provider 是否可解析、当前进程内是否存在以 `ShizuPosed-` 开头的线程、Shizuku 是否在运行。结果归约为 `NOT_INSTALLED / UNSUPPORTED / SHIZUKU_DOWN / MANAGER_READY / HOOKED`。
- 插件中心的状态卡按结果提供跳转：打开 ShizuPosed 管理器、打开 Shizuku、查看项目说明、重新检测。
- 主壳不代替用户给其它应用授予 Shizuku 权限；「去授权」只跳转到对应的插件页面，由插件自己发起授权请求。

### 标注为假设的内容

- 状态 provider 的具体 URI、游标列名和未激活时的返回内容在两份来源里都没有说明，因此检测只判断 provider 是否可解析，不读取其内容。
- 「当前进程是否被 hook」只能靠线程名前缀推断（README 提到线程名为 `ShizuPosed-*`），这是启发式判断。

## 6. 已知限制

- 插件的 `openPtyFd` 只返回 PTY 主端描述符，不返回 `ptyId`。主壳因此无法调用 `resizePty` 和 `closePty`：窗口尺寸只在打开时生效，改变字号或旋转屏幕后需要重新建立会话；关闭会话靠关闭描述符和 `close()`。
- 插件索引条目没有包名字段，主壳只能在 `LinuxPluginPackages.CONSUMER_PACKAGES` 里静态登记「消费方包名 → 插件 id」。目前只登记了应用构建器（`com.abyss.plugin.appbuilder`）；新增消费方插件时必须同步登记。
- Linux 插件仓库的说明要求契约 AIDL 只保留一份。主壳为了独立编译保留了一份逐字副本（`core/linux-runtime/src/main/aidl/com/abyss/plugin/linux/runtime/`），两份副本需要人工保持同步。
- PTY 输出按 UTF-8 解码，多字节字符恰好跨读取边界时会出现乱码。
- 消费方不调用 `registerCallback` 时，其进程死亡后会话要等到 grant 过期或主壳退出才回收。

## 7. 验证范围

- 已验证：CI 编译、`core/plugin` 与 `core/shell` 的 JVM 单元测试（状态归约、错误码映射、会话账本、ShizuPosed 状态归约）。
- 未验证：与 Linux 插件、Shizuku、ShizuPosed 的真机联调，包括 PTY 实际交互、grant 续签在真实插件上的表现、ShizuPosed 各状态在真机上的呈现。这些需要安装对应应用的设备，本版没有条件执行。
