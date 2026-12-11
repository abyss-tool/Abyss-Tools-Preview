package com.abyss.tools.core.appearance

/**
 * DC-019 · abyss-appearance-prefs-v2 一次性迁移（第七轮方案 §6，P1，
 * 纯 JVM —— 经 [PrefsSnapshot] 键值抽象与 SharedPreferences 解耦）。
 *
 * ## 迁移语义（N-WP-006 同款纪律）
 *
 *  - **幂等**：flag `appearance_prefs_v2_migrated` 只跑一次（进程内
 *    重复调用 / 重复升级均零副作用）；
 *  - **只迁移程序足迹值，用户主动调过的任意值原样保留**：v2 新键在
 *    首启迁移时不存在用户值（全新键位），旧键 `appearance_bg_blur_
 *    enabled` 的开关值**位型等值拷贝**到 `appearance_bg_gaussian_
 *    enabled`（开关无浮点歧义；radius 键不变不迁）；
 *  - **旧键保留一个版本不删**（供回滚读取，P6 清理批次再议）；
 *  - 新键默认全关 / 趋零 = 零打扰：不迁移不改变现状观感（FR-018）。
 *
 * 消费方（SettingsRepository init）：`migrate(read)` 得写回表后逐项
 * apply —— 迁移决策与 I/O 分离，决策全组合可 JVM 单测。
 */
object AppearancePrefsV2Migration {

    /** 幂等 flag（写入持久层，非内存态）。 */
    const val KEY_MIGRATED_FLAG = "appearance_prefs_v2_migrated"

    /** 旧键（v1 · DC-013）：保留一个版本不删。 */
    const val KEY_LEGACY_BLUR_ENABLED = "appearance_bg_blur_enabled"

    /** 新键（v2 · DC-019 §6 全表）。 */
    const val KEY_GAUSSIAN_ENABLED = "appearance_bg_gaussian_enabled"
    const val KEY_GAUSSIAN_PROFILE = "appearance_bg_gaussian_profile"
    const val KEY_FROST_ENABLED = "appearance_bg_frost_enabled"
    const val KEY_FROST_INTENSITY = "appearance_bg_frost_intensity"
    const val KEY_SCRIM_ENABLED = "appearance_bg_scrim_enabled"
    const val KEY_GLASS_SNAPSHOT_SCALE = "wallpaper_glass_snapshot_scale"
    const val KEY_IN_APP_SCRIM_LIGHT = "wallpaper_in_app_scrim_light"

    /** 持久层只读快照（键不存在 = null；I/O 由消费方实现）。 */
    fun interface PrefsSnapshot {
        fun read(key: String): Any?
    }

    /**
     * 纯函数迁移决策：返回应写回的键值表（空表 = 无需迁移 / 已迁移）。
     *
     * @param snapshot 持久层只读快照（含幂等 flag 与全部旧值）。
     */
    fun migrate(snapshot: PrefsSnapshot): Map<String, Any> {
        // 幂等：flag 已置 → 零写回。
        if (snapshot.read(KEY_MIGRATED_FLAG) == true) return emptyMap()

        val writes = LinkedHashMap<String, Any>()

        // ① 高斯开关：旧 blur_enabled 位型等值拷贝（用户开过模糊 =
        //    升级后高斯层开着，观感连续；没开过 = 默认关，零打扰）。
        //    已有 v2 值（理论不可能，防御）不覆盖。
        if (snapshot.read(KEY_GAUSSIAN_ENABLED) == null) {
            val legacy = snapshot.read(KEY_LEGACY_BLUR_ENABLED)
            writes[KEY_GAUSSIAN_ENABLED] = legacy == true
        }

        // ② 程序足迹默认值：仅在键缺位时写入（全新键位，无用户值可覆）。
        if (snapshot.read(KEY_GAUSSIAN_PROFILE) == null) {
            writes[KEY_GAUSSIAN_PROFILE] = GaussianBlurProfile.BASELINE.name
        }
        if (snapshot.read(KEY_FROST_ENABLED) == null) {
            writes[KEY_FROST_ENABLED] = false
        }
        if (snapshot.read(KEY_FROST_INTENSITY) == null) {
            writes[KEY_FROST_INTENSITY] = FrostSpec.DEFAULT_INTENSITY
        }
        if (snapshot.read(KEY_SCRIM_ENABLED) == null) {
            writes[KEY_SCRIM_ENABLED] = true
        }
        if (snapshot.read(KEY_GLASS_SNAPSHOT_SCALE) == null) {
            writes[KEY_GLASS_SNAPSHOT_SCALE] = GlassSampleSpec.DEFAULT_SNAPSHOT_SCALE
        }
        if (snapshot.read(KEY_IN_APP_SCRIM_LIGHT) == null) {
            writes[KEY_IN_APP_SCRIM_LIGHT] = InAppWallpaperScrimPolicy.LIGHT_DEFAULT
        }

        // ③ flag 最后置位（与②同批写回，原子性由消费方一次 apply 承载）。
        writes[KEY_MIGRATED_FLAG] = true
        return writes
    }
}
