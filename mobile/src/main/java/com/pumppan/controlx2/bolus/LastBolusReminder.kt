package com.pumppan.controlx2.bolus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.shortTime24
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.pumppan.controlx2.bolus.state.BolusLimits
import com.pumppan.controlx2.bolus.state.BolusReminderStrength
import com.pumppan.controlx2.bolus.state.buildBolusReminder
import java.time.Instant

/**
 * 「上次大剂量」提示行：左侧为上次交付量，右侧可挂说明入口。
 *
 * 数据同源首页「上次大剂量」窗口：`DataStore.lastBolusStatusResponse`（48/49 号响应）的
 * `deliveredVolume` + `timestamp`，由 `MainActivity` 收到报文时写入；这里不新造通路、不发请求。
 * 该值是泵实际执行过的交付量，**包含被取消或只打了部分的量**（那也是真实发生过的事）。
 *
 * 剂量缺失且没有说明入口 → 整行不渲染，不留占位。
 * 展示强度：2 小时内警示色 + 加粗；2–24 小时弱化；更早不显示。
 * 时间用绝对时间（`pumpTimeToLocalTz` + [shortTime24] 的 24 小时制），不做相对时间刷新。
 */
@Composable
fun LastBolusReminder(
    modifier: Modifier = Modifier,
    onOpenHelp: (() -> Unit)? = null,
) {
    val dataStore = LocalDataStore.current
    val response by dataStore.lastBolusStatusResponse.observeAsState()
    val deviceName by dataStore.setupDeviceName.observeAsState()
    val model = remember(deviceName) { determinePumpModel(deviceName.orEmpty()) }
    val increment = remember(model) { BolusLimits.forModel(model).bolusIncrementMilliunits }

    val volume = response?.deliveredVolume ?: 0L
    if (volume <= 0L && onOpenHelp == null) return

    val dose = if (volume > 0L) formatDose(volume.toInt(), increment) else null
    val timestamp = response?.timestamp ?: 0L
    var reminderText: String? = null
    var strong = false

    if (volume > 0L && dose != null) {
        if (timestamp <= 0L) {
            // 有剂量但时间戳缺失：只显示剂量，不显示 1970。
            reminderText = stringResource(R.string.bolus_v2_last_bolus_unknown_time, dose)
        } else {
            val localTimestamp = pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(timestamp))
            val reminder = remember(localTimestamp, volume) {
                buildBolusReminder(volume, localTimestamp, Instant.now())
            }
            if (reminder != null) {
                val timeText = shortTime24(localTimestamp)
                reminderText = stringResource(R.string.bolus_v2_last_bolus, dose, timeText)
                strong = reminder.strength == BolusReminderStrength.STRONG
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (reminderText != null) {
            Text(
                text = reminderText,
                style = if (strong) {
                    MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = if (strong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }

        onOpenHelp?.let { openHelp ->
            Text(
                text = stringResource(R.string.help_open),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clickable { openHelp() },
            )
        }
    }
}
