package com.pumppan.controlx2.bolus.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BolusDoseRulesTest {

    private val limits = BolusLimits.Default

    @Test
    fun check_acceptsOnGridValue() {
        val check = BolusDoseRules.check(1_950, BolusDoseSegment.TOTAL, limits)
        assertTrue(check.isValid)
        assertEquals(1_950, check.nearest)
    }

    @Test
    fun check_reportsOffGridNeighbours() {
        // 1.99 U = 1990 mU，最近的两个合法值是 1.95 / 2.00。
        val check = BolusDoseRules.check(1_990, BolusDoseSegment.TOTAL, limits)
        assertEquals(BolusDoseIssue.NOT_ALIGNED, check.issue)
        assertEquals(1_950, check.lower)
        assertEquals(2_000, check.upper)
        assertEquals(2_000, check.nearest)
    }

    @Test
    fun check_rejectsOffGridBelowOneUnit() {
        // 0.14 U = 140 mU，泵上直接退回输入界面；最近合法值是 0.15 U。
        val check = BolusDoseRules.check(140, BolusDoseSegment.TOTAL, limits)
        assertEquals(BolusDoseIssue.NOT_ALIGNED, check.issue)
        assertEquals(100, check.lower)
        assertEquals(150, check.upper)
        assertEquals(150, check.nearest)
    }

    @Test
    fun check_rejectsBelowMinimum() {
        // 0.04 U 低于泵的最小剂量，只给最小的合法值。
        val check = BolusDoseRules.check(40, BolusDoseSegment.TOTAL, limits)
        assertEquals(BolusDoseIssue.BELOW_MINIMUM, check.issue)
        assertEquals(50, check.lower)
    }

    @Test
    fun check_rejectsNegativeAndAboveMaximum() {
        assertEquals(BolusDoseIssue.NEGATIVE, BolusDoseRules.check(-50, BolusDoseSegment.TOTAL, limits).issue)
        assertEquals(
            BolusDoseIssue.ABOVE_MAXIMUM,
            BolusDoseRules.check(limits.maxBolusMilliunits + 50, BolusDoseSegment.TOTAL, limits).issue,
        )
    }

    @Test
    fun checks_normalOnlyLooksAtTotal() {
        val draft = BolusDraft(nowMilliunits = 1_990, shape = BolusShape.NORMAL)
        assertEquals(1, BolusDoseRules.checks(draft, limits).size)
    }

    @Test
    fun checks_extendedAlsoChecksEachLeg() {
        // 总量 2.00U 对齐，但两段各自不在网格：必须逐段列出，不能只看总量。
        val draft = BolusDraft(
            nowMilliunits = 1_025,
            laterMilliunits = 975,
            extendedSeconds = 3_600,
            shape = BolusShape.DUAL,
        )
        val checks = BolusDoseRules.checks(draft, limits)
        assertEquals(3, checks.size)
        assertNull(checks.first().issue) // TOTAL 2000 合法
        assertEquals(BolusDoseIssue.NOT_ALIGNED, checks[1].issue) // IMMEDIATE 1025
        assertEquals(BolusDoseIssue.NOT_ALIGNED, checks[2].issue) // EXTENDED 975
    }

    @Test
    fun firstInvalid_prefersBoundsOverGridNoise() {
        // 总量低于下限且不在网格：只返回一条「低于下限」，不叠加网格错误。
        val draft = BolusDraft(nowMilliunits = 40, shape = BolusShape.NORMAL)
        val invalid = BolusDoseRules.firstInvalid(draft, limits)
        assertEquals(BolusDoseIssue.BELOW_MINIMUM, invalid?.issue)
    }

    @Test
    fun firstInvalid_returnsNullWhenEverythingIsDeliverable() {
        val draft = BolusDraft(nowMilliunits = 1_950, shape = BolusShape.NORMAL)
        assertNull(BolusDoseRules.firstInvalid(draft, limits))
    }

    @Test
    fun toValidationError_mapsSegmentsBackToExistingCodes() {
        assertEquals(
            BolusValidationError.AMOUNT_BELOW_MINIMUM,
            BolusDoseRules.toValidationError(BolusDoseRules.check(0, BolusDoseSegment.TOTAL, limits)),
        )
        assertEquals(
            BolusValidationError.IMMEDIATE_BELOW_MINIMUM,
            BolusDoseRules.toValidationError(BolusDoseRules.check(0, BolusDoseSegment.IMMEDIATE, limits)),
        )
        assertEquals(
            BolusValidationError.EXTENDED_TOTAL_BELOW_MINIMUM,
            BolusDoseRules.toValidationError(BolusDoseRules.check(0, BolusDoseSegment.EXTENDED, limits)),
        )
        assertEquals(
            BolusValidationError.INCREMENT_NOT_ALIGNED,
            BolusDoseRules.toValidationError(BolusDoseRules.check(1_990, BolusDoseSegment.TOTAL, limits)),
        )
    }

    @Test
    fun format_isFixedTwoDecimals() {
        assertEquals("1.99", BolusDoseRules.format(1_990))
        assertEquals("0.05", BolusDoseRules.format(50))
    }
}
