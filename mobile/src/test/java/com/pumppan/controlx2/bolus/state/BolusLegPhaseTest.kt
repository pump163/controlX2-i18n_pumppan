package com.pumppan.controlx2.bolus.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 立即段 / 延展段的唯一判定入口 [BolusDelivery.legPhase]。
 *
 * 细条、通知、表单、入口都读它；这些用例守住两件事：
 * 1. 双波立即段结束后必须翻到 EXTENDED，但会话身份仍是普通（isExtendedBolus=false）；
 * 2. 证据不足时落 UNKNOWN，不猜成立即段或延展段。
 */
class BolusLegPhaseTest {

    @Test
    fun activeImmediate_isImmediate() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            immediateLegDoneAtMillis = null,
        )
        assertEquals(BolusLegPhase.IMMEDIATE, delivery.legPhase)
    }

    @Test
    fun twin_afterImmediateDone_isExtended_butIdentityStaysNormal() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            hasExtendedLeg = true,
            immediateLegDoneAtMillis = 1_000L,
        )
        assertEquals(BolusLegPhase.EXTENDED, delivery.legPhase)
        assertFalse("双波输完后仍是普通会话", delivery.isExtendedBolus)
    }

    @Test
    fun pureExtended_isExtendedAndIdentityExtended() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = false,
        )
        assertEquals(BolusLegPhase.EXTENDED, delivery.legPhase)
        assertTrue(delivery.isExtendedBolus)
    }

    @Test
    fun confirmingImmediate_isImmediate() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.CONFIRMING,
            bolusId = 1,
            hasImmediateLeg = true,
        )
        assertEquals(BolusLegPhase.IMMEDIATE, delivery.legPhase)
    }

    @Test
    fun unknownState_doesNotGuessALeg() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.UNKNOWN,
            bolusId = 1,
            hasImmediateLeg = true,
            immediateLegDoneAtMillis = null,
        )
        assertEquals(BolusLegPhase.UNKNOWN, delivery.legPhase)
    }

    @Test
    fun finished_isNone() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.IDLE,
            bolusId = 1,
            hasImmediateLeg = true,
            finishedAtMillis = 1_000L,
        )
        assertEquals(BolusLegPhase.NONE, delivery.legPhase)
    }

    @Test
    fun normalImmediateWithoutExpectedEnd_mayNotHaveExtendedLeg() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            immediateLegDoneAtMillis = null,
            expectedEndAtMillis = null,
        )
        assertFalse(delivery.mayHaveExtendedLeg)
    }

    @Test
    fun twinImmediateWithExpectedEnd_mayHaveExtendedLeg() {
        val delivery = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            immediateLegDoneAtMillis = null,
            expectedEndAtMillis = 1_000_000L,
        )
        assertTrue("双波即使立即段还在打，也要为 46 留一次查询", delivery.mayHaveExtendedLeg)
    }
}
