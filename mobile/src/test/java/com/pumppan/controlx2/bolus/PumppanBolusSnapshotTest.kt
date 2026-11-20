package com.pumppan.controlx2.bolus

import com.jwoglom.controlx2.R
import com.pumppan.controlx2.bolus.state.BolusDelivery
import com.pumppan.controlx2.bolus.state.BolusDeliveryState
import com.pumppan.controlx2.bolus.state.BolusOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 快照 → 通知内容的映射测试，重点覆盖延展段的两个判据：
 * - `extendedRunning` 必须由真实运行证据驱动（不能只看 endText）；
 * - 纯方波 `hasImmediateLeg=false` 也必须被识别为延展会话。
 */
class PumppanBolusSnapshotTest {

    private fun snapshot(
        phase: BolusDeliveryState = BolusDeliveryState.ACTIVE,
        hasImmediateLeg: Boolean = true,
        extendedRunning: Boolean = false,
        terminal: Boolean = false,
        extendedDoseText: String? = null,
    ) = PumppanBolusSnapshot(
        phase = phase,
        bolusId = 1,
        doseText = "1.00",
        extendedDoseText = extendedDoseText,
        startText = "12:30",
        endText = if (extendedDoseText != null) "14:30" else null,
        connected = true,
        cancellable = true,
        terminal = terminal,
        dismissed = false,
        awaitingCancelConfirm = false,
        hasImmediateLeg = hasImmediateLeg,
        extendedRunning = extendedRunning,
    )

    @Test
    fun normalActive_usesDeliveringTitle() {
        val content = snapshot().toContent(BolusOutcome.Pending)!!
        assertEquals(R.string.bolus_notif_title_delivering, content.titleRes)
        assertEquals(R.string.bolus_notif_body_delivering, content.textRes)
    }

    @Test
    fun dualExtendedRunning_usesExtendedTitleAndExtendedDose() {
        val content = snapshot(
            extendedRunning = true,
            extendedDoseText = "2.00",
        ).toContent(BolusOutcome.Pending)!!
        assertEquals(R.string.bolus_notif_title_extended, content.titleRes)
        assertEquals(R.string.bolus_notif_body_extended, content.textRes)
        assertEquals(listOf("2.00", "14:30"), content.textArgs)
    }

    @Test
    fun pureExtendedWithoutImmediateLeg_usesExtendedTitle() {
        val content = snapshot(
            hasImmediateLeg = false,
            extendedRunning = true,
            extendedDoseText = "2.00",
        ).toContent(BolusOutcome.Pending)!!
        assertEquals(R.string.bolus_notif_title_extended, content.titleRes)
    }

    @Test
    fun terminalSuccess_usesDoneBody() {
        val content = snapshot(
            phase = BolusDeliveryState.IDLE,
            terminal = true,
        ).toContent(BolusOutcome.Success)!!
        assertEquals(R.string.bolus_notif_title_done, content.titleRes)
        assertEquals(R.string.bolus_notif_body_done, content.textRes)
    }

    @Test
    fun immediateLeg_running_hidesPersistentBolusAction() {
        val current = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            expectedEndAtMillis = 1_000L,
        )
        assertEquals(true, shouldHideBolusAction(current))
    }

    @Test
    fun immediateLeg_confirming_hidesPersistentBolusAction() {
        val current = BolusDelivery(
            state = BolusDeliveryState.CONFIRMING,
            bolusId = 1,
            hasImmediateLeg = true,
        )
        assertEquals(true, shouldHideBolusAction(current))
    }

    @Test
    fun dualExtendedLeg_running_keepsPersistentBolusAction() {
        val current = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = true,
            expectedEndAtMillis = 1_000L,
            immediateLegDoneAtMillis = 0L,
        )
        assertEquals(false, shouldHideBolusAction(current))
    }

    @Test
    fun pureExtended_running_keepsPersistentBolusAction() {
        val current = BolusDelivery(
            state = BolusDeliveryState.ACTIVE,
            bolusId = 1,
            hasImmediateLeg = false,
            expectedEndAtMillis = 1_000L,
        )
        assertEquals(false, shouldHideBolusAction(current))
    }

    @Test
    fun cancellingImmediate_hidesPersistentBolusAction() {
        val current = BolusDelivery(
            state = BolusDeliveryState.CANCELLING,
            bolusId = 1,
            hasImmediateLeg = true,
            expectedEndAtMillis = 1_000L,
        )
        assertEquals(true, shouldHideBolusAction(current))
    }
}
