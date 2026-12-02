package com.jwoglom.controlx2.presentation.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartTimeRangeSelector
import com.jwoglom.controlx2.presentation.screens.sections.components.TimeRange
import com.jwoglom.controlx2.presentation.screens.sections.components.VicoCgmChart
import com.jwoglom.controlx2.presentation.theme.Spacing
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.DayOfWeek

/**
 * CGM 图表全屏视图。
 *
 * 复用首页 [VicoCgmChart] 绘图层；顶部是 1/3/6/12/24h 时间窗与退出图标，
 * 左下角日期选择、右下角 TIR 报表入口。大剂量 / 碳水等事件图层后续并入本视图。
 *
 * 日期区间数据源：当前图表仍按“最近 N 小时”取数；历史某日的区间查询随历史
 * 补拉能力一并接入（见定时/历史日志后续任务），本页先把选择器与选中态落地。
 */
@Composable
fun CgmChartFullScreen(
    navController: NavHostController? = null,
    historyLogViewModel: HistoryLogViewModel? = null,
) {
    var selectedTimeRange by remember { mutableStateOf(TimeRange.SIX_HOURS) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var calendarOpen by remember { mutableStateOf(false) }
    var visibleMonth by remember { mutableStateOf(YearMonth.from(selectedDate)) }

    // 进入全屏强制横屏，离开恢复；MainActivity 已声明 configChanges，不会因转屏重建丢导航状态。
    val activity = LocalView.current.context as? Activity
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        onDispose {
            activity?.requestedOrientation = previous ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部：时间窗选择 + 退出全屏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = Spacing.Small, vertical = Spacing.Small),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChartTimeRangeSelector(
                    selectedRange = selectedTimeRange,
                    onRangeSelected = { selectedTimeRange = it },
                )
                IconButton(
                    onClick = { navController?.popBackStack() },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        Icons.Default.FullscreenExit,
                        contentDescription = stringResource(R.string.cgm_fullscreen_exit),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // 图表主体
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                VicoCgmChart(
                    historyLogViewModel = historyLogViewModel,
                    timeRange = selectedTimeRange,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 底部：日期选择（左） + TIR 报表入口（右）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = Spacing.Small, vertical = Spacing.Small),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = false,
                    onClick = {
                        visibleMonth = YearMonth.from(selectedDate)
                        calendarOpen = true
                    },
                    leadingIcon = {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text(
                            selectedDate.format(DateTimeFormatter.ofPattern("MM/dd")),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
                TextButton(onClick = { navController?.navigate(Screen.TimeInRange.route) }) {
                    Text(stringResource(R.string.cgm_tir_report))
                }
            }
        }
    }

    if (calendarOpen) {
        CgmDatePickerDialog(
            visibleMonth = visibleMonth,
            selectedDate = selectedDate,
            onMonthChange = { visibleMonth = it },
            onDateSelected = { selectedDate = it },
            onDismiss = { calendarOpen = false },
        )
    }
}

/** 全屏图表用日期选择弹窗：月视图 + 选中高亮，取消 / 确定。 */
@Composable
private fun CgmDatePickerDialog(
    visibleMonth: YearMonth,
    selectedDate: LocalDate,
    onMonthChange: (YearMonth) -> Unit,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingDate by remember { mutableStateOf(selectedDate) }
    val monthTitle = DateTimeFormatter.ofPattern("yyyy/MM").format(visibleMonth.atDay(1))
    // 周一开头与截图“日一二三四五六”不同，这里沿用系统周一起始的常见排法；表头按 LocalDate 周一映射。
    val weekHeaders = listOf("一", "二", "三", "四", "五", "六", "日")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(R.string.cgm_calendar_select_title),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleSmall,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 月份翻页
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clickable { onMonthChange(visibleMonth.minusMonths(1)) }
                            .padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Text(monthTitle, style = MaterialTheme.typography.titleSmall)
                    Box(
                        modifier = Modifier
                            .clickable { onMonthChange(visibleMonth.plusMonths(1)) }
                            .padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                // 周表头
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekHeaders.forEach { header ->
                        Text(
                            header,
                            modifier = Modifier.weight(1f).padding(vertical = 1.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 月初在周一起始的偏移
                val firstDayOffset = when (visibleMonth.atDay(1).dayOfWeek) {
                    DayOfWeek.MONDAY -> 0
                    DayOfWeek.TUESDAY -> 1
                    DayOfWeek.WEDNESDAY -> 2
                    DayOfWeek.THURSDAY -> 3
                    DayOfWeek.FRIDAY -> 4
                    DayOfWeek.SATURDAY -> 5
                    DayOfWeek.SUNDAY -> 6
                    else -> 0
                }
                val daysInMonth = visibleMonth.lengthOfMonth()
                val cells = buildList {
                    repeat(firstDayOffset) { add(null) }
                    for (day in 1..daysInMonth) add(visibleMonth.atDay(day))
                }
                val rows = cells.chunked(7)

                rows.forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        repeat(7) { index ->
                            val date = row.getOrNull(index)
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (date != null) {
                                    val isSelected = date == pendingDate
                                    val isToday = date == LocalDate.now()
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(26.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                                            )
                                            .clickable { pendingDate = date },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            date.dayOfMonth.toString(),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = when {
                                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                                isToday -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDateSelected(pendingDate)
                onDismiss()
            }) {
                Text(stringResource(R.string.cgm_calendar_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cgm_cancel))
            }
        },
    )
}
