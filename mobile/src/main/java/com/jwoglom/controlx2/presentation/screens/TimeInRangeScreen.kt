package com.jwoglom.controlx2.presentation.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.components.DialogScreen

/**
 * 达标时间（TIR）占位页。
 *
 * 当前仅承接首页 IOB/TIR 卡片的点击跳转；历史与趋势统计属远期能力，
 * 本页先给一个只读占位，正文见 [R.string.tir_placeholder_body]。
 */
@Composable
fun TimeInRangeScreen(navController: NavHostController? = null) {
    DialogScreen(
        title = stringResource(R.string.tir_placeholder_title),
        buttonContent = {
            TextButton(onClick = { navController?.popBackStack() }) {
                Text(stringResource(R.string.self_check_back))
            }
        }
    ) {
        item {
            Text(
                text = stringResource(R.string.tir_placeholder_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
