package com.jwoglom.controlx2.presentation.components.input

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.enums.GlucoseUnit

/**
 * 血糖单位切换 + 锁定按钮的**共享组件**。
 *
 * CGM 校准页、后续的 CGM 设置/血糖输入页都复用这一份：单位值来自
 * `Prefs.glucoseUnit()` / `DataStore.glucoseUnitPreference`，锁定状态来自
 * `Prefs.glucoseUnitLocked()`，不在各页面各建一套偏好。
 */
@Composable
fun GlucoseUnitToggle(
    unit: GlucoseUnit,
    locked: Boolean,
    onUnitChange: (GlucoseUnit) -> Unit,
    onLockChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = unit == GlucoseUnit.MGDL,
            enabled = enabled && !locked,
            onClick = { onUnitChange(GlucoseUnit.MGDL) },
            label = { Text(stringResource(R.string.glucose_unit_mgdl)) },
        )
        FilterChip(
            selected = unit == GlucoseUnit.MMOL,
            enabled = enabled && !locked,
            onClick = { onUnitChange(GlucoseUnit.MMOL) },
            label = { Text(stringResource(R.string.glucose_unit_mmol)) },
        )
        Spacer(Modifier.weight(1f))
        IconToggleButton(
            checked = locked,
            enabled = enabled,
            onCheckedChange = onLockChange,
        ) {
            Icon(
                imageVector = if (locked) Icons.Filled.Lock else Icons.Outlined.LockOpen,
                contentDescription = stringResource(
                    if (locked) R.string.glucose_unit_unlock else R.string.glucose_unit_lock,
                ),
            )
        }
    }
}
