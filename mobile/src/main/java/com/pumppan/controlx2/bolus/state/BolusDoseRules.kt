package com.pumppan.controlx2.bolus.state

import java.util.Locale

/**
 * 大剂量「一个数是否真的能打出去」的唯一判定。
 *
 * 泵只在固定步进网格上接受剂量（X2/Mobi 都是 0.05 U = 50 mU），
 * 但向导计算结果、预设、旧数据都可能落到 1.990 U 这类网格外的值。
 * 所有入口（手工输入、向导建议/改写、预设保存/应用、确认页、发送前）都走这里，
 * 不在各页面复制 `% increment` 之类的判断。
 *
 * 这里只**判定与给出最近的两个合法值**，不替用户取整：
 * 取整方向涉及临床选择，必须由用户自己决定。
 */
enum class BolusDoseSegment {
    /** 整次大剂量总量（普通形状即立即段）。 */
    TOTAL,

    /** 双波 / 方波的立即段。 */
    IMMEDIATE,

    /** 双波 / 方波的延后段。 */
    EXTENDED,
}

enum class BolusDoseIssue {
    NEGATIVE,

    /** 低于该段允许的最小剂量。 */
    BELOW_MINIMUM,

    /** 高于该段允许的最大剂量。 */
    ABOVE_MAXIMUM,

    /** 不在泵的输注步进网格上。 */
    NOT_ALIGNED,
}

/**
 * 一个剂量的判定结果。
 *
 * [lower] / [upper] 是包围该值的两个**合法**剂量（已裁剪到 min..max），
 * [nearest] 是 half-up 的最近合法值；后三者只用于提示文案，不自动写回。
 */
data class BolusDoseCheck(
    val segment: BolusDoseSegment,
    val milliunits: Int,
    val issue: BolusDoseIssue?,
    val lower: Int = 0,
    val upper: Int = 0,
    val nearest: Int = 0,
) {
    val isValid: Boolean get() = issue == null
}

object BolusDoseRules {

    /**
     * 单段判定。顺序固定：负数 → 低于下限 → 高于上限 → 不在网格。
     * 下限/上限来自 [limits]，本文件不写任何型号分支。
     */
    fun check(
        milliunits: Int,
        segment: BolusDoseSegment,
        limits: BolusLimits = BolusLimits.Default,
    ): BolusDoseCheck {
        val increment = limits.bolusIncrementMilliunits.coerceAtLeast(1)
        val minimum = minimumFor(segment, limits)
        val maximum = limits.maxBolusMilliunits.coerceAtLeast(minimum)

        if (milliunits < 0) {
            return BolusDoseCheck(
                segment = segment,
                milliunits = milliunits,
                issue = BolusDoseIssue.NEGATIVE,
                lower = minimum,
                upper = alignUp(minimum, increment, maximum),
                nearest = minimum,
            )
        }

        if (milliunits < minimum) {
            return BolusDoseCheck(
                segment = segment,
                milliunits = milliunits,
                issue = BolusDoseIssue.BELOW_MINIMUM,
                lower = minimum,
                upper = alignUp(minimum + increment, increment, maximum),
                nearest = minimum,
            )
        }

        if (milliunits > maximum) {
            val lower = alignDown(maximum, increment, minimum)
            return BolusDoseCheck(
                segment = segment,
                milliunits = milliunits,
                issue = BolusDoseIssue.ABOVE_MAXIMUM,
                lower = lower,
                upper = maximum,
                nearest = lower,
            )
        }

        if (milliunits % increment != 0) {
            val lower = alignDown(milliunits, increment, minimum)
            val upper = alignUp(milliunits, increment, maximum)
            return BolusDoseCheck(
                segment = segment,
                milliunits = milliunits,
                issue = BolusDoseIssue.NOT_ALIGNED,
                lower = lower,
                upper = upper,
                nearest = if (milliunits - lower <= upper - milliunits) lower else upper,
            )
        }

        return BolusDoseCheck(
            segment = segment,
            milliunits = milliunits,
            issue = null,
            lower = milliunits,
            upper = milliunits,
            nearest = milliunits,
        )
    }

    /**
     * 按草稿形状拆成需要检查的段：
     * - 普通：只看总量；
     * - 方波 / 双波：总量 + 立即段 + 延后段（总量对齐不代表两段都对齐）。
     */
    fun checks(
        draft: BolusDraft,
        limits: BolusLimits = BolusLimits.Default,
    ): List<BolusDoseCheck> {
        val total = check(draft.totalMilliunits, BolusDoseSegment.TOTAL, limits)
        if (draft.shape == BolusShape.NORMAL) return listOf(total)
        return listOf(
            total,
            check(draft.nowMilliunits, BolusDoseSegment.IMMEDIATE, limits),
            check(draft.laterMilliunits, BolusDoseSegment.EXTENDED, limits),
        )
    }

    /**
     * 第一个必须拦下的段。优先级：负值 → 低于下限 → 高于上限 → 不在网格，
     * 避免一条 0.04 U 同时弹「低于下限」和「不在网格」两句。
     */
    fun firstInvalid(
        draft: BolusDraft,
        limits: BolusLimits = BolusLimits.Default,
    ): BolusDoseCheck? {
        val all = checks(draft, limits)
        return all.firstOrNull { it.issue == BolusDoseIssue.NEGATIVE }
            ?: all.firstOrNull { it.issue == BolusDoseIssue.BELOW_MINIMUM }
            ?: all.firstOrNull { it.issue == BolusDoseIssue.ABOVE_MAXIMUM }
            ?: all.firstOrNull { it.issue == BolusDoseIssue.NOT_ALIGNED }
    }

    /** 把统一判定映射回既有错误码，发送层/表单元校验继续沿用原有枚举。 */
    fun toValidationError(check: BolusDoseCheck): BolusValidationError = when (check.issue) {
        BolusDoseIssue.NEGATIVE -> BolusValidationError.NEGATIVE_AMOUNT
        BolusDoseIssue.BELOW_MINIMUM -> when (check.segment) {
            BolusDoseSegment.TOTAL -> BolusValidationError.AMOUNT_BELOW_MINIMUM
            BolusDoseSegment.IMMEDIATE -> BolusValidationError.IMMEDIATE_BELOW_MINIMUM
            BolusDoseSegment.EXTENDED -> BolusValidationError.EXTENDED_TOTAL_BELOW_MINIMUM
        }

        BolusDoseIssue.ABOVE_MAXIMUM -> BolusValidationError.AMOUNT_ABOVE_MAXIMUM
        BolusDoseIssue.NOT_ALIGNED, null -> BolusValidationError.INCREMENT_NOT_ALIGNED
    }

    /** 与界面 `formatDose` 同口径：固定两位小数，0.05 网格也显示 0.05。 */
    fun format(milliunits: Int): String =
        String.format(Locale.US, "%.2f", milliunits / 1000.0)

    private fun minimumFor(segment: BolusDoseSegment, limits: BolusLimits): Int = when (segment) {
        BolusDoseSegment.TOTAL -> limits.minBolusMilliunits
        BolusDoseSegment.IMMEDIATE -> limits.minImmediateMilliunits
        BolusDoseSegment.EXTENDED -> limits.clientMinExtendedCheckMilliunits
    }

    private fun alignDown(value: Int, increment: Int, minimum: Int): Int {
        val aligned = (value / increment) * increment
        return aligned.coerceIn(minimum, value)
    }

    private fun alignUp(value: Int, increment: Int, maximum: Int): Int {
        val aligned = ((value + increment - 1) / increment) * increment
        // 上限本身可能不在网格上（泵侧 Max Bolus 是整数单位，通常是网格值）；
        // 先夹到上限，避免 coerceIn 出现 min > max。
        return aligned.coerceAtMost(maximum)
    }
}
