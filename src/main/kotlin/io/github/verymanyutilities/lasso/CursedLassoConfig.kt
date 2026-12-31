package io.github.verymanyutilities.lasso

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection
import kotlin.math.max
import kotlin.math.min

/**
 * 诅咒套索模块自己的配置（不改共享的 [io.github.verymanyutilities.VmuConfig]）。
 *
 * 读取顺序：Rebar 设置文件 `settings/cursed_lasso.yml` → 内置资源文件 → 代码内置默认值。
 * 配置项缺失或非法时回退到该配置项的默认值。
 */
object CursedLassoConfig {

    /** `capture-max-health` 取该值（或任意负数）时表示使用 ExU2 原版公式 `clamp(最大生命 / 4, 4, 10)`。 */
    const val FORMULA: Double = -1.0

    private const val DEFAULT_CAPTURE_MAX_HEALTH: Double = FORMULA
    private const val DEFAULT_SOUL_CAPTURE: Boolean = true

    data class Settings(
        /** 可捕捉的当前血量上限（点）；[FORMULA] 表示按原版公式计算。 */
        val captureMaxHealth: Double,
        /** 击杀敌对生物时是否把灵魂吸入快捷栏中空的诅咒套索。 */
        val soulCapture: Boolean,
    )

    /** 配置段；两级读取都失败时为 null，此时全部使用代码内置默认值。 */
    private val section: ConfigSection? by lazy {
        loadSettingsSection(VmuKeys.CURSED_LASSO, "cursed_lasso")
    }

    val settings: Settings by lazy {
        val s = section
        val rawMaxHealth = s?.get("capture-max-health", ConfigAdapter.DOUBLE, DEFAULT_CAPTURE_MAX_HEALTH)
            ?: DEFAULT_CAPTURE_MAX_HEALTH
        Settings(
            // 负数一律视为「使用公式」；其余按固定阈值（限制为非负）。
            captureMaxHealth = if (rawMaxHealth < 0.0) FORMULA else rawMaxHealth,
            soulCapture = s?.get("soul-capture", ConfigAdapter.BOOLEAN, DEFAULT_SOUL_CAPTURE) ?: DEFAULT_SOUL_CAPTURE,
        )
    }

    /**
     * 目标当前血量不超过该值时才可被诅咒套索捕捉（单位：点，1 点 = 半颗心，与原版 `getHealth()` 一致）。
     *
     * - 默认（`capture-max-health: -1`）：`clamp(最大生命 / 4, 4, 10)`，与 ExU2 `ItemGoldenLasso` 源码一致——
     *   例如僵尸 / 骷髅（20 点）阈值为 5 点（2.5 颗心），末影人（40 点）为 10 点（5 颗心），
     *   低血量生物（如鸡，若可捕捉）保底 4 点；
     * - 配置为非负值时：直接使用配置的固定阈值。
     */
    fun captureThreshold(maxHealth: Double): Double {
        val configured = settings.captureMaxHealth
        if (configured >= 0.0) return configured
        return max(4.0, min(10.0, maxHealth / 4.0))
    }
}
