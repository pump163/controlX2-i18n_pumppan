package com.pumppan.controlx2.ledger

import com.pumppan.controlx2.bolus.BolusTerminalStatus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.R
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通知页流水卡（第一刀：只做大剂量），拆成 header / 每笔行 / footer 三段，
 * 由调用方放进同一个 LazyColumn 里逐条渲染（见 Notifications.kt）。
 *
 * 布局依据设计 §6 / §19.3：
 * - 进行中的笔**置顶**，不参与时间倒序；
 * - 已终态的笔按终态时刻倒序；
 * - 只显示一笔一行，展开报文明细留待后续（第一刀不做）。
 *
 * 数据来自进程内 [BolusLedger]，不读数据库、不发任何泵请求。
 */

/** 读流水并推进进行中笔的宽限期计时；多个调用点共享同一份快照。 */
@Composable
fun rememberLedgerEntries(): List<LedgerEntry> {
    val version = BolusLedger.version.value
    val entries = remember(version) { BolusLedger.entries() }
    val ongoing = entries.filter { it.isOngoing }

    // 有进行中的笔时每秒推进一次：宽限期到期要把笔收成「未确认结束」。
    LaunchedEffect(ongoing.isNotEmpty()) {
        while (ongoing.isNotEmpty()) {
            delay(TICK_MS)
            BolusLedger.sweep(System.currentTimeMillis())
        }
    }

    return entries
}

@Composable
private fun ledgerCardColor(): Color =
    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)

/** 卡片顶部：标题 + 说明，只有上面两个角是圆的。 */
@Composable
fun PumppanBolusLedgerHeader(count: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, end = 12.dp)
            .background(
                ledgerCardColor(),
                RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp),
            )
            .padding(horizontal = 12.dp)
            .padding(top = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.ledger_bolus_title),
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.ledger_bolus_note),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (count == 0) {
            Text(
                text = stringResource(R.string.ledger_bolus_empty),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** 流水内部分区标题：待处理 / 历史，沿用卡片底色保持连续。 */
@Composable
fun PumppanBolusLedgerSectionLabel(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(ledgerCardColor())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }
}

/** 单笔流水：一行一条，由 LazyColumn 的 items 逐条调用。 */
@Composable
fun PumppanBolusLedgerRow(entry: LedgerEntry, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(ledgerCardColor())
            .padding(horizontal = 12.dp),
    ) {
        LedgerRow(entry = entry, ongoing = entry.isOngoing)
    }
}

/** 卡片底部：只留一条带下圆角的收口，避免行与行之间出现断层。 */
@Composable
fun PumppanBolusLedgerFooter(modifier: Modifier = Modifier) {
    Spacer(
        modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
            .height(10.dp)
            .background(
                ledgerCardColor(),
                RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
            ),
    )
}

@Composable
private fun LedgerRow(entry: LedgerEntry, ongoing: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .padding(bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // 左侧色条：进行中 = 主色，已终态 = 描边色；不靠颜色单独表意，右侧仍有文字。
            Spacer(
                Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .background(
                        if (ongoing) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    entry.hasBothLegs -> stringResource(R.string.ledger_bolus_twin_title)
                    entry.isExtended -> stringResource(R.string.ledger_bolus_extended_title)
                    else -> stringResource(R.string.ledger_bolus_title_short)
                },
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusLine(entry),
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = rowTimeText(entry, ongoing),
                maxLines = 1,
                softWrap = false,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun statusLine(entry: LedgerEntry): String {
    val delivered = entry.legDeliveredTotal
    val requested = entry.legRequestedTotal
    val lastAt = clock(entry.lastSeenAtMillis)

    return when (entry.phase) {
        BolusLedgerPhase.REQUESTING ->
            stringResource(R.string.ledger_bolus_phase_requesting)

        BolusLedgerPhase.DELIVERING -> {
            // 双波进行中只报「当前腿」的量：立即 0.75 + 延展 2.25 不能合计成 3.00，
            // 否则用户会以为泵正在按 3.00 U 输注。
            val extendedLeg = entry.runningExtendedLeg
            val amount = if (entry.hasBothLegs) {
                entry.requestedForLeg(extendedLeg) ?: entry.deliveredForLeg(extendedLeg)
            } else {
                requested ?: delivered
            }
            if (amount != null && amount > 0) {
                val template = if (entry.hasBothLegs) {
                    if (extendedLeg) R.string.ledger_bolus_extended_delivering
                    else R.string.ledger_bolus_immediate_delivering
                } else {
                    R.string.ledger_bolus_amount_delivering
                }
                stringResource(template, u(amount), lastAt)
            } else {
                stringResource(R.string.ledger_bolus_phase_delivering)
            }
        }

        BolusLedgerPhase.UNKNOWN ->
            stringResource(R.string.ledger_bolus_phase_unknown)

        BolusLedgerPhase.FINISHED -> finishedLine(entry)
    }
}

@Composable
private fun finishedLine(entry: LedgerEntry): String {
    val delivered = entry.legDeliveredTotal
    val requested = entry.legRequestedTotal
    val terminal = terminalText(entry.terminalStatusId)

    // 双波终态按腿分开写，不能用合计；单腿保持原有「部分/完成」判定。
    if (entry.hasBothLegs) {
        val immediate = entry.immediateDeliveredMilliUnits ?: entry.immediateRequestedMilliUnits
        val extended = entry.extendedDeliveredMilliUnits ?: entry.extendedRequestedMilliUnits
        if (immediate != null && immediate > 0 && extended != null && extended > 0) {
            return "${stringResource(R.string.ledger_bolus_legs_summary, u(immediate), u(extended), terminal)}"
        }
    }

    // 部分输注：只有 V2（或已有 requested）才能判定，V1 先标「请求量待确认」。
    return when {
        delivered != null && requested != null && requested > 0 && delivered < requested ->
            "${stringResource(R.string.ledger_bolus_amount_partial, u(delivered), u(requested))} · $terminal"

        delivered != null && delivered > 0 ->
            "${stringResource(R.string.ledger_bolus_amount_complete, u(delivered))} · $terminal"

        delivered != null && requested == null && entry.terminalStatusId == TERMINAL_COMPLETE ->
            stringResource(R.string.ledger_bolus_amount_pending_confirmation, u(delivered))

        else -> terminal
    }
}

@Composable
private fun terminalText(statusId: Int?): String = when (statusId) {
    TERMINAL_COMPLETE -> stringResource(R.string.ledger_bolus_term_complete)
    TERMINAL_USER -> stringResource(R.string.ledger_bolus_term_user)
    TERMINAL_ALARM -> stringResource(R.string.ledger_bolus_term_alarm)
    TERMINAL_MALFUNCTION -> stringResource(R.string.ledger_bolus_term_malfunction)
    TERMINAL_WIRELESS -> stringResource(R.string.ledger_bolus_term_wireless)
    TERMINAL_REJECTED -> stringResource(R.string.ledger_bolus_term_rejected)
    TERMINAL_PLGS -> stringResource(R.string.ledger_bolus_term_plgs)
    else -> stringResource(R.string.ledger_bolus_phase_unknown)
}

private fun rowTimeText(entry: LedgerEntry, ongoing: Boolean): String {
    val start = clock(entry.startedAtMillis)
    val end = entry.endedAtForRowMillis
    return when {
        ongoing -> start
        end != null && end != entry.startedAtMillis -> "$start–${clock(end)}"
        else -> clock(entry.sortAtMillis)
    }
}

/** 毫单位 → U（两位小数）。只做展示，不改数据层精度。 */
private fun u(milliUnits: Long): String =
    String.format(Locale.US, "%.2f", milliUnits / 1000.0)

private fun clock(millis: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))

private const val TICK_MS = 1_000L

// BolusStatus 的 id 统一来自共享常量表，界面不再写数字。
private const val TERMINAL_USER = BolusTerminalStatus.USER_CANCELLED
private const val TERMINAL_ALARM = BolusTerminalStatus.ALARM
private const val TERMINAL_MALFUNCTION = BolusTerminalStatus.MALFUNCTION
private const val TERMINAL_COMPLETE = BolusTerminalStatus.COMPLETE
private const val TERMINAL_WIRELESS = BolusTerminalStatus.WIRELESS
private const val TERMINAL_REJECTED = BolusTerminalStatus.REJECTED
private const val TERMINAL_PLGS = BolusTerminalStatus.PLGS
