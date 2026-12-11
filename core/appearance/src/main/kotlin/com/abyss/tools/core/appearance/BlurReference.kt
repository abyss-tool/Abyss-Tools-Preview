package com.abyss.tools.core.appearance

/**
 * DC-019（第七轮方案 §7.1 / §7.2）· 高斯模糊「按参考图设置」参数槽位
 * （P1 落槽，P5 标定）。
 *
 * ## 输入缺口（必须明示，禁止假成功）
 *
 * 用户要求「高斯模糊效果按照我给的图片设置」，但**参考图未随消息
 * 送达** —— 本对象**不编造任何按图锁定的数值**：`PROFILE == null`
 * 即未标定（[isCalibrated] == false），UI 的 `REFERENCE` 档必须置灰
 * 并回执「参考图未标定」（FR-019 / AC §7.2-6），禁止宣称已按图设置。
 *
 * ## 标定协议（收到图后执行，P5）
 *
 * 1. 参考图落 `tools/fixtures/`（仅离线资产，不进发布包、不上传）；
 * 2. `tools/calibrate_blur_reference.py` 对 `sigmaPx / radius /
 *    downscale / edgeFade / tintMix` 网格搜索（边缘阶跃响应半高宽 +
 *    平坦区 SSIM + 高光溢出三指标拟合），输出常量表；
 * 3. 常量落本对象（含 `referenceHash` = 参考图 SHA-256，仅本地留痕）；
 * 4. `tools/validate_blur_reference.py` 入 local_gate 第 16 步 +
 *    `BlurReferenceGoldenTest` 锁定常量表，防手改。
 */
object BlurReference {

    /**
     * 参考图标定档（**未标定 = null**；字段含义见方案 §7.1 参数槽位表）。
     * 标定后所有字段非空且互相一致（golden 单测钉死）。
     */
    val PROFILE: BlurReferenceProfile? = null

    /** 是否已按参考图标定（false = REFERENCE 档置灰）。 */
    val isCalibrated: Boolean
        get() = PROFILE != null
}

/**
 * 参考图标定常量（方案 §7.1 槽位）：标定前全部缺位（null），
 * 标定后由 P5 落数值并加 golden 锁 —— 三处一致（常量表 / golden /
 * 门禁脚本）才允许宣称「已按图设置」。
 */
data class BlurReferenceProfile(
    /** 等效高斯标准差（设备逻辑像素）。 */
    val sigmaPx: Float,
    /** StackBlur 等效半径（0..32，降采样后像素）。 */
    val radius: Int,
    /** 模糊输入降采样分母。 */
    val downscale: Int,
    /** 盒式模糊趟数（2 = 三角核）。 */
    val passes: Int,
    /** 边缘衰减曲线（0 硬边 / 1 全羽化）。 */
    val edgeFade: Float,
    /** 高光色散外溢系数。 */
    val chromaticBleed: Float,
    /** 模糊层与原图混合 alpha。 */
    val tintMix: Float,
    /** 参考图 SHA-256（仅本地留痕，不落图片本体）。 */
    val referenceHash: String,
) {
    init {
        // 标定档一旦落值即自校验（fail-closed：坏常量表在构造期即红，
        // 不等 golden 才发现）。
        require(radius in 0..BlurSpec.MAX_RADIUS) { "参考档 radius 越界：$radius" }
        require(downscale >= 1) { "参考档 downscale 越界：$downscale" }
        require(passes >= 1) { "参考档 passes 越界：$passes" }
        require(edgeFade in 0f..1f) { "参考档 edgeFade 越界：$edgeFade" }
        require(chromaticBleed >= 0f) { "参考档 chromaticBleed 越界：$chromaticBleed" }
        require(tintMix in 0f..1f) { "参考档 tintMix 越界：$tintMix" }
        require(referenceHash.length == 64 && referenceHash.all { it.isDigit() || it in 'a'..'f' }) {
            "参考档 referenceHash 须为 64 位 hex"
        }
    }
}
