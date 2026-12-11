package com.abyss.tools.core.common.background

/**
 * N-BG-008 §5.1 D-1 · `.mpkg` 容器形态（内部判定模型，不进 DC-014 清单）。
 *
 * 本仓的 `.mpkg` 不是一种格式，而是两种互不相交的容器（R-26 同名异义）：
 *  - [ZIP_SCENE]：N-BG-005 ZIP 场景包（`PK\x03\x04` + 唯一安全 `scene.json`，
 *    schema `abyss-scene-v1` + 白名单媒体），可解包、可轻量互动；
 *  - [PKGM]：N-BG-006 移动端明文偏移容器（u32 `magicLen` 前缀 + `"PKGM"` + ASCII
 *    版本 + u32 条目数 + 条目表），只读浏览、零落盘、零清单写入；
 *  - [PKGV]：N-BG-011 桌面端 `scene.pkg` 明文偏移容器（同一布局）；
 *  - [IMAGE]：N-WP-002 普通图片（MediaStore.Images 行语义分类 —— 表内
 *    即图片，非内容嗅探；MIME 白名单与 AppearanceImageCache 对齐）；
 *  - [NONE]：非 mpkg 容器（媒体 / 未知）。
 *
 * 对外语义（D-1 双形态一等公民）：[BackgroundFileSignature.SourceKind.MPKG]
 * 保留既有语义（= ZIP 形态，既有单测断言不动），[SourceKind.MPKG_PKGM] 为
 * 本规格新增（= PKGM 形态）。`SignatureResult.container` 对 `MPKG` 恒为
 * [ZIP_SCENE]、对 `MPKG_PKGM` 恒为 [PKGM]、`MPKG_PKGV` 恒为 [PKGV]、对其余恒为 [NONE]（`IMAGE`
 * 不经内容嗅探产生，仅由扫描通道 A 的 Images 表直判，N-WP-002 §4.4）。
 *
 * 纯 JVM 零 Android 依赖（ARC-008）；不序列化、不进发布通道（DC-014 零变更）。
 */
enum class MpkgContainerKind { NONE, ZIP_SCENE, PKGM, PKGV, IMAGE }
