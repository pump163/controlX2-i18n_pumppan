package com.pumppan.controlx2.query

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMGlucoseAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest

/**
 * 查询域组装请求时需要的外部事实。
 *
 * 这些值来自运行期（泵 API 版本、CGM 会话门控），但查询层不能反向依赖
 * `presentation`。调用方在发查询前把当前事实打包进来，`QueryDomainRequests`
 * 只负责按域组装命令。
 */
data class QueryContext(
    /** 当前泵协议版本；未知时按 V2.5 兜底（与 `apiVersion()` 旧实现一致）。 */
    val apiVersion: ApiVersion = KnownApiVersion.API_V2_5.get(),
    /** CGM 查询是否放行；`false` 时剔除 EGV/警示线这类纯 CGM 请求。 */
    val cgmQueryAllowed: Boolean = true,
)

/** 该消息是否属于 CGM 数据域。用于从既有命令表里剔除，而不是重排命令表。 */
fun Message.isCgmQuery(): Boolean =
    this is CGMStatusRequest || this is CurrentEGVGuiDataRequest ||
        this is CGMGlucoseAlertSettingsRequest
