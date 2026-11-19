package com.pumppan.controlx2.query

/**
 * 控制页三个只读设置子页的进程内首帧预热。
 *
 * 口径（2026-11-19 用户确认）：
 * - 配置文件设置、快速大剂量、CIQ 设置，进入页面才查一次，冷启动首次进入要等泵回包；
 * - App 启动且泵连接后延时 [DELAY_MS] 各拉一次，把结果填进进程内 DataStore；
 * - 页面进入时仍按原逻辑刷新一次，并继续由 QueryCoordinator 按域周期查询；
 * - 只预热这三个**一级子页**。快速大剂量内部的具体档位、CGM 的 G6/G7 配对页属于
 *   二级页面，数据少、写入流程重，预热收益不大，暂不纳入。
 *
 * 预热只是一次性动作，不改变 `onlyWhenVisible=true` 的周期策略：页面不可见时，
 * 查询器仍不会按 60s 持续轮询。
 */
object PageSettingsPrewarm {

    /** 启动后等泵连接稳定、首屏查询让出链路，再读这些慢变配置。 */
    const val DELAY_MS = 60_000L

    /**
     * 域与域之间的间隔。
     *
     * 一个域最多 2 条请求，单域一次 bulk 已经很小；真正的尖峰来自“几个域同时发”。
     * 逐域错开 1 秒，既能把回包窗口让开，也不至于把预热拖成十几秒。
     */
    const val BATCH_GAP_MS = 1_000L

    val domains: List<String> = listOf(
        QueryDomainRequests.PROFILE,
        QueryDomainRequests.PUMP_GLOBALS,
        QueryDomainRequests.CONTROL_IQ_SETTINGS,
    )

    /**
     * 进程级完成标记。
     *
     * 用进程级而不是 Activity 级：旋转屏幕 / 重进 Activity 不算冷启动，
     * 不应再发一遍；进程被杀后对象重建，下一次启动自然会重新预热。
     */
    @Volatile
    private var warmed = false

    fun isWarmed(): Boolean = warmed

    fun markWarmed() {
        warmed = true
    }
}
