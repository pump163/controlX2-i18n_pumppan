package com.jwoglom.controlx2.shared.util

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 血糖单位换算的**唯一共享实现**。
 *
 * - 内部 canonical 值统一为 mg/dL 整数；mmol/L 只用于显示，来回切换不累积误差。
 * - 换算按 1 mmol/L = 18 mg/dL（与 Tandem 手册、现有向导一致）。
 * - [format] 负责展示：mg/dL 不带小数，mmol/L 强制一位小数。
 * - [parseToMgdl] 只做格式/换算，不做临床范围校验；范围由调用方按场景（指血 / CGM）裁决。
 */
object GlucoseConverter {
    /** 1 mmol/L = 18 mg/dL。 */
    const val MGDL_PER_MMOL = 18.0
    const val MGDL_TO_MMOL_FACTOR = 1.0 / MGDL_PER_MMOL

    fun convert(value: Double, from: GlucoseUnit, to: GlucoseUnit): Double {
        if (from == to) return value
        return when (to) {
            GlucoseUnit.MMOL -> value * MGDL_TO_MMOL_FACTOR
            GlucoseUnit.MGDL -> value * MGDL_PER_MMOL
        }
    }

    /** 展示文本。mg/dL 为整数；mmol/L 强制一位小数（如 13 → 13.0）。 */
    fun format(value: Int, unit: GlucoseUnit): String {
        return when (unit) {
            GlucoseUnit.MGDL -> value.toString()
            GlucoseUnit.MMOL -> String.format(Locale.US, "%.1f", value / MGDL_PER_MMOL)
        }
    }

    /**
     * 解析用户输入为 canonical mg/dL。返回 null 表示空值或非法格式。
     *
     * - mg/dL：只接受整数，出现小数点即非法。
     * - mmol/L：接受一位或多位小数，乘 18 后四舍五入为 mg/dL。
     */
    fun parseToMgdl(text: String, unit: GlucoseUnit): Int? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return when (unit) {
            GlucoseUnit.MGDL -> {
                if (!trimmed.all(Char::isDigit)) return null
                trimmed.toIntOrNull()
            }
            GlucoseUnit.MMOL -> {
                val value = trimmed.toDoubleOrNull() ?: return null
                if (value <= 0.0) return null
                (value * MGDL_PER_MMOL).roundToInt()
            }
        }
    }
}
