# HANDOFF · pumppan 分支交接记录

> 生成日期：2026-11-02（构建产物时间 2026-11-03 00:02）　最后同步：**2026-12-02 常驻通知取消按钮按腿区分文案**（延展腿→取消延展、立即腿→取消立即、分辨不出兜底取消大剂量；新旧两个通知器同口径；中文按钮/中态文案对齐「立即/延展」；定向 bolus 单测、release mobile+wear 出包并装机）。前序：定时预设整条链模板 + 预设页单列卡片；修复大剂量完成后常驻通知不回落；定时页体验收口（待确认按钮定位聚焦；键盘弹出只藏底栏右键；移除提醒 5 分钟默认预设）；通知体系收口（3001 并入常驻 id=1；4121 提醒闹钟升 `setAlarmClock`；提醒并入进度通道，旧 reminder.v1 转 legacy 删除；真机部分回归通过，延展/UNKNOWN/临床接管场景待补）
> 分支：`pumppan`　工作树：`D:\Programming\controlX2-i18n_pumppan`
> 当前已提交 HEAD：`8a96a55f`（定时预设整条链模板 + 预设页单列灰卡与三点菜单；修复 3 笔预设只回填 2 笔；补存储往返/迁移测试）。前序 `98c87053` 修复大剂量完成后常驻通知残留输注中视图、`432f52f8` 定时页体验收口、`50c421de` 通知收口真机部分回归交接、`6a8af40e` 3001 并入常驻 + 提醒闹钟升 setAlarmClock、`82e791ef` 修复 DONE 误撤事后提醒与完成行开始时刻、`524be722` 杀进程边界交接、`fc31453d` 后续笔提醒幂等调度、`6aa809d4` 定时确认通知独立通道。工作树个人草稿未入库。
> **提交范围（2026-11-12 历史快照）**：代码与 `docs/HANDOFF-pumppan.md`、`docs/upstream-pr-candidates.md`；**其余 docs 一律不入库**（归档 8 份、`README`/索引/设计文档改动只留在工作区）。个人笔记（`docs/doubao 历史.txt`、`docs/trae-cn 历史.txt`、`docs/危险指令 pass.txt`）同样未提交。**当前口径以顶部 2026-11-30 节为准。**
> 本文档自包含，可脱离对话记录直接接手。
>
> **2026-11-21 交接**：先读下面「2026-11-21 Phase 0」；再读「2026-11-21 双波按腿收尾」；11-13~11-26 的已拍板/已实现/半成品查 `docs/决策台账.md`（v2）。

## 阶段现状小结（2026-12-01 关键保存点）

**总体：主体程序链路已跑通，进入真机补验与细节收口阶段。** 代码均已提交并推 Gitee `i18n-origin/pumppan`，工作树干净（仅 `docs/我的/` 个人草稿未跟踪）；mobile/wear release 出包，mobile 已装机 `4c49b224`。

**已收口（代码 + 编译/单测/出包通过）**
- 定时大剂量链：三阶段交互、首笔锁定、滚动校验、2/3 笔收尾、纯内存流水、到点提醒/确认通知、事后提醒闹钟 `setAlarmClock`；剂量校验统一走 `BolusDoseRules`。
- 通知体系：3001 大剂量进度并入常驻 id=1；4102 进度、4103 确认、4121 事后提醒分通道；旧 `reminder.v1` 转 legacy 清理；修复完成后常驻残留「输注中」视图不回落（`98c87053`）。
- 定时页体验：待确认按钮独立 item 并进确认态定位聚焦；键盘弹出只藏底栏右键；移除提醒 5 分钟默认预设。
- 定时预设：整条链模板（首笔 + 后续笔间隔/剂量），修复 3 笔预设只回填 2 笔；预设页定时预设单列灰卡 + 右侧三点菜单，摘要整条链。
- CGM 状态三源、G7 回填、设置/校准独立入口、泵端高低警示线等已落；向导计算器血糖回退/清空口径收口。
- 泵能力下限（BL-25）：X2 纯方波最小速率 **0.1 U/hr（100 mU/hr）**——0.5 U 方波最短 5h，0.5/8=0.0625 U/hr 低于下限会被泵提示改 5h。已入能力档案可配置项；X2 不远程发起延展、Mobi 未证实，暂不接 App 闸门，供后续向导/校验按「延展段剂量/时长 ≥ 下限」反推最短时长与最小剂量。

**待真机/设备补验（不依赖改码即可推进）**
- 定时链第③阶段真机执行/输注/应用/完成（2~3 笔链）；常驻通知合并回归：延展进行中文案已验（通知「延后段正在输注」/细条「延展正在输注」），仍待双波延展 3 按钮、延展终态按腿收尾、立即段隐藏大剂量导航、UNKNOWN 核对、二次确认态、临床失败接管（3100 独立、常驻清空）。
- CGM：X2+G7 校准闸门、新传感器验收、11C 终止提示复现去重；Mobi D17/P9 LoadStatus；D20/P7 临基 0.2–0.9 U/hr 写回。
- 历史补拉自适应、CGM 图表图例/图层/时间线对齐；定时预设单列卡片真机排版与三点菜单复核。

**挂起（等证据，先不落码）**
- 「关掉免确认开关后通知仍要求确认」：新链起链读 prefs 方向核对无误；运行中链确认模式是启动快照、中途切开关不回填旧链，为主要嫌疑。等下次带截图再区分旧链快照不跟随还是新链误进确认态。
- 4103 确认通道级别（USAGE_ALARM vs USAGE_NOTIFICATION）：本轮维持现状，确认 alarm 流仍被压低再评估。

**已知保守边界**：杀进程后内存定时链不持久化恢复（定为可接受低风险，不补持久化）；即时胰岛素/临基控制页 X2 全只读，仅大剂量可执行。

## 2026-12-02 模拟器联调：wear 独立模式旁路（A 路径，仅配置不改码）

无真机手表，用两台模拟器联调 wear↔phone：`emulator-5554`=phone36(Android16)、`emulator-5556`=wearOS33(Android13)。Companion 配对死路：AVD 蓝牙为用户态 stub、两实例间无射频链路；phone 模拟器未登 Google 账号；`www.google.com:443` 超时，两侧 `connectedNodes` 恒空，wear 收不到 `/to-client/connected`。

**A 路径（已落地，仅写 prefs）**：wear `WearX2.xml` 置 `device-role=PUMP_HOST`、`tos-accepted/app-setup-complete/service-enabled=true`、`pump-setup-complete=false`、`glucose-unit=MMOL`、`current-pump-sid=627`。wear 脱离 `WaitingForPhone`，起 `WearPumpCommService` 独立流程，落在 `PumpFinderSelect`（Select pump / Scanning for pumps）；进程存活、无 FATAL/ANR。已授 `BLUETOOTH_SCAN/CONNECT`、`ACCESS_COARSE_LOCATION`、`POST_NOTIFICATIONS`，BLE 空扫（模拟器无设备，预期）。模板：`D:\Programming\temp\ctrlx2-emulator\wear-WearX2.xml`，截图 `w2/w3.png`。

**B 路径（phone 侧 mock 已落地，wear 侧待带）**：纯配置到不了有数据的 Landing——`DataStore` 全内存、不回填持久 prefs（仅 `currentPumpSid` seed）；独立模式仍需 BLE 直连真泵；`PUMP_HOST` 且 `pump-setup-complete=true` 仍落 `WaitingForPhone` 的 else 分支。phone 侧已用调试旁路解决：启动回填 `StatePrefs`→`DataStore`、调试 mock 数据源灌示例泵消息并置 `pumpConnected`、路由直进 Landing；开关走 prefs 不硬编码。

## 2026-12-02 模拟器联调：phone Dashboard CGM mock 旁路（B 路径 phone 侧落地）

无真泵前提下，在 `emulator-5554`=phone36(Android16) 跑通 Dashboard 的 CGM 图表与状态卡片。仅 phone，wear 待 phone 收尾后带（wear 无图表，仅读数+趋势箭头）。

**实现（调试旁路，默认关闭，release/真机不受影响）**
- 开关：`PumppanPrefs.KEY_DEBUG_MOCK_PUMP`（`pumppan-debug-mock-pump`，默认 false）；`debugMockPumpEnabled/setDebugMockPumpEnabled`。
- `mobile/.../debug/MockPumpState.kt`（object）：`seed(dataStore, sid)` 灌连接/电量/储药/IOB/基础率/实时 CGM/会话状态与两个首页 Response（`TimeSinceResetResponse`、`BasalLimitSettingsResponse`），并把 `pumpSetupStage` 置终态 `PUMPX2_PUMP_CONNECTED`；`seedHistoryLogs(repo, sid)` 协程注入 72 条 Dexcom G6 历史日志（近 6h、5min 一点、基线 120、幅度 35 正弦，clamp 70..180）。
- `MainActivity.onCreate`：glucoseUnit 回填后、MessageBus 初始化前挂载 mock 块；sid ≤0 时持久化默认 627，再用同一 sid seed 与入库（避免 ViewModel sid 不一致读不到曲线）。
- 断连回调短路：`FROM_PUMP_PUMP_DISCONNECTED` / `FROM_PUMP_PUMP_NOT_CONNECTED` 在 mock 开关开启时直接 `return`。模拟器无保存外设，CommService 预检会报 `pump not saved peripheral` 并隐式断连，不短路会把 mock 的 `pumpConnected=true` 冲成 false、顶部横幅停在「已断开，正在重新连接（第 5/7 步）」。

**验证（release APK 装机模拟器，冷启动进 Landing）**
- 顶部蓝条显示泵图标 + `t:slim X2 ***789`（非断开警告横幅）；电量 82%、储药 125u；读数 128 mg/dL ↗；IOB 0.45U；TIR 100%（mock 全在 70..180 区间）。
- 图表 3h/6h/12h/24h 切换正常：折线按时间轴定位，高限橙虚线 180、低限红虚线 70；宽窗口左侧无 mock 数据属预期。72 条 G6 入库、cargo 26B 完整、parse 值 >0；6h 窗 70 桶入段、单段连续。
- 数据链路要点：G6 时间戳走 `PumpClock.pumpTimeSecToPhoneInstant(pumpTimeSec)` 换算到手机 epoch；查询按 `pumpSid` 过滤；`latestItemsForTypes` 只取最近 N 条、时间窗裁剪在 bucket 聚合层做。
- 真机 production 不可 root，DB 经 `run-as cp` 到 app `files/` 再 `exec-out run-as cat` 字节透传（PowerShell `>` 会按文本改编码，须 `cmd /c` 重定向保字节）。真机标准 CGM 记录不足（G7 仅 11 条、G6/Gx/FSL 为 0），主曲线以可控 mock 为准；真机 DB 仅作叠加图层参考（本地 `D:\Programming\temp\ctrlx2-emulator\databases\`）。

**遗留/未做**
- 叠加图层未注入：大剂量(280/20)、基础率变更(3)、碳水(48)、模式事件；图表底部基础率轴暂为空。
- TIR 仅有达标率；对照真机微泰 Aidex 主页，最高/最低/最大波动卡、传感器剩余寿命等扩展项待后续（TIR 细化排期在后）。
- wear 侧联调、二级页面 Response 空态降级待真机/后续验证。
- 参考呈现：真机 `com.microtech.aidexx`（微泰 Aidex）主页——大数值+单位、传感器剩余、6/12/24h 图、时段 TIR、最高/最低/最大波动、底部事件 tab。

## 2026-12-01 修复：大剂量完成后常驻通知残留「输注中」不回落

**现象（设备 `4c49b224`，用户反馈，无现场截图）**
3001 并入常驻 id=1 后，普通大剂量输注完成很久，常驻通知仍挂「大剂量正在输注…」；长按展开是「取消大剂量 / 大剂量」两个动作；点进 app、会话状态刷新后常驻才恢复默认。旧独立 3001 方案无此问题。

**根因（桥视图残留）**
- `BolusServiceNotice` 有两套常驻视图：进行中 `view` 与终态 `terminalView`，`noticeView() = terminalView ?: view`。
- 输注中 `setView(进行中视图)` 写 `view`；完成走 `showTerminalView(已完成视图, TTL)` 只写 `terminalView`，**没清 `view`**。
- TTL 到点 `clearTerminal` 只清 `terminalView`，回退到残留的 `view`（输注中视图），常驻于是变回「正在输注」+ 取消/大剂量动作，长期挂着；直到会话清空 `setView(null)` 才撤。
- TTL：普通成功终态 `service.bolusStatusTtlMs=30s`，延展终态 `terminalTtlMs=600s`。

**修复**
- `BolusServiceNotice.showTerminalView()` 接管终态时同步 `view = null`（与 `setView()` 对称清 `terminalView`）；TTL 过期后 `noticeView()` 为 null，回退默认服务状态，不再回退残留进行中视图。
- 新增 `BolusServiceNoticeTest`（Robolectric）：① 进行中视图 → 终态视图 → TTL 回调跑完后 `noticeView()` 为 null；② 新进行中视图覆盖终态视图。

**验证**
- `:mobile:testDebugUnitTest` 定向新桥测试通过；全量 `:mobile:testDebugUnitTest` BUILD SUCCESSFUL。
- `:mobile:assembleRelease :wear:assembleRelease` BUILD SUCCESSFUL；APK 已覆盖 `D:\Programming\apk`（`mobile-release_pumppan.apk` / `wear-release_pumppan.apk`）。
- 边界：真机回落表现待下次大剂量完成后复核；延展/UNKNOWN/临床接管终态路径同走 `showTerminalView`，一并受益。

**仍挂起（等截图）**
- 「关掉确认开关后通知仍要求确认」：新链起链读 prefs 方向核对无误，运行中链的确认模式是启动快照、中途切开关不回填旧链。用户已清掉旧通知，先不落码；下次带截图再区分是旧链快照不跟随还是新链误进确认态。

## 2026-12-02 常驻通知取消按钮：按当前腿区分文案

**现象（设备 `4c49b224`，用户反馈）**
常驻通知 3 个按键功能正常，但正文已是「延展大剂量正在…」时，下方按钮仍写兜底的「取消大剂量」。App 已能分清当前是延展腿还是立即腿，取消动作本身也只能停当前这条腿，按钮文案应随腿型区分。

**判定口径（与细条 `BolusStatusStrip` 一致）**
- 延展腿（`programKind == PURE_EXTENDED` 或 `legPhase == EXTENDED`）→「取消延展」；
- 立即腿（`legPhase == IMMEDIATE`）→「取消立即」；
- `current == null` / `legPhase == NONE/UNKNOWN` 分辨不出 → 兜底「取消大剂量」。

**改动**
- `PumppanBolusNotifier.kt`：`post(..., current)` 已有当前腿；新增私有 `cancelActionRes(current)` 按腿选 key（`bolus_v2_cancel_extended` / `bolus_v2_cancel_immediate` / `bolus_notif_action_cancel`），取消 action 文案由它决定。
- `BolusNotifications.kt`：`post(...)` 增补 `current: BolusDelivery?` 参数，`render()` 把 `delivery()` 结果下传；同口径 `cancelActionRes(current)`。
- `values-zh-rCN/strings.xml`：按钮与取消中态文案对齐「立即 / 延展」术语——`取消普通→取消立即`、`取消扩展→取消延展`，`正在取消普通→正在取消立即`、`正在取消扩展→正在取消延展`、`扩展正在输注（连接中断）→延展正在输注（连接中断）`；英文 `standard / extended` 保持不变。细条与通知共用这两条按钮 key，口径随之统一。

**验证**
- `:mobile:testDebugUnitTest --tests "com.pumppan.controlx2.bolus.*"` 通过；`:mobile:assembleRelease :wear:assembleRelease` BUILD SUCCESSFUL。
- APK 已覆盖 `D:\Programming\apk`（`mobile-release_pumppan.apk` / `wear-release_pumppan.apk`），mobile 已 `adb install -r` 装机 `4c49b224`。
- 待真机复核：下次立即段 / 双波延展段进行中时，常驻通知按钮分别显示「取消立即」「取消延展」；证据不足时回落「取消大剂量」。

## 2026-12-02 定时预设：整条链模板 + 预设页单列卡片

**用户诉求**
1. 预设页定时预设改为单列一行（普通预设仍 2 列），卡片样式与普通预设统一（灰色填充、圆角、右侧三点）。
2. 摘要整条链：`编号 首笔U +间隔m 第2笔 +间隔m 第3笔`，例 `1 0.05U +20m 0.05U +15m 0.05U`。
3. 修复：存了 3 笔的定时预设，应用回填只填回 2 笔。

**根因**
旧 `ScheduledPreset` 只存「一条后续笔（间隔+剂量）」，首笔与第三笔不落盘；回填时还显式清空首笔/第三笔，所以 3 笔链套用到表单只剩 2 笔。

**本轮落工作树（3 源码 + 2 strings + 1 测试）**
- `scheduled/ScheduledPresets.kt`：模型改为 `ScheduledPreset(firstDoseMilliunits, links: List<ScheduledPresetLink>)`；JSON 新格式 `{first, links:[{delay,dose}]}`；旧扁平 `{delay,dose}` 兼容迁移为单条后续笔、首笔留空；非法 link（delay=0/dose=0）剔除，首笔与后续笔全空的条目过滤。
- `presentation/screens/sections/ScheduledBolusTab.kt`：`currentPresetFromForm()` 从整表生成整条链（首笔 + 两条后续笔）；`applyPreset()` 整条回填 doses/intervals，提醒重置为关；套用 toast 简化为「已套用预设 N」。
- `bolus/BolusPresetsTab.kt`：定时预设由横向 chip 改为单列 `ScheduledPresetRow`（surfaceVariant 0.45f 灰填充、8dp 圆角、44dp 高、编号 + 链摘要 + 右侧三点菜单：套用 / 管理）；链摘要 `scheduledChainText`。
- 测试 `ScheduledPresetsStoreTest.kt`：三笔链往返、首笔-only、旧格式迁移、非法条目过滤、`isConfigured` 判定。

**验证**
- 定向 `:mobile:testDebugUnitTest --tests ScheduledPresetsStoreTest` 通过；全量 mobile 单测通过。
- `:mobile:assembleRelease :wear:assembleRelease` BUILD SUCCESSFUL；APK 覆盖到 `D:\Programming\apk`。
- 源码/字符串/测试/文档提交 `8a96a55f`，待推 Gitee `i18n-origin/pumppan`。

**未做 / 待验**
- 提醒配置不进预设模板（沿用既有留白：绝对时刻/提醒永远执行前现算）。
- 旧迁移条目首笔留空，套用后需用户补首笔；真机卡片单行排版与三点菜单待复核。

## 2026-12-01 定时页体验收口：确认按钮定位 / 底栏键盘收口 / 移除提醒默认预设

**用户拍板**
1. 步进器本轮**不做**；将来若做，剂量步长跟随泵 increment。间隔 / 提醒分钟保持手输；绝对时刻 TimePicker 不优先（场景很少）。
2. 键盘弹出时底栏**只隐藏右键**（下一步/执行/应用），左键与「＋存预设」保留；不藏整条动作行。
3. 保留现有「3 笔编排 + 执行链 + 确认按钮」固定结构与逐笔置灰逻辑；一笔一屏抽屉（C 方案）暂缓，留多笔/延展后续。
4. 待确认按钮**拆成独立 LazyColumn item**：从通知或别处进入 ALERTING/WARNING 确认态时，直接把按钮滚入视口并聚焦，不用滑动找；确认按钮不上移到页面顶部。

**本轮落工作树（5 文件）**
- `presentation/screens/sections/ScheduledBolusTab.kt`：
  - 新增 `confirmFocus`（FocusRequester）/ `confirmReveal`（BringIntoViewRequester）/ `imeVisible`（`WindowInsets.ime`）；`LaunchedEffect(snapshot?.state)` 仅在进入/离开确认态那一帧 `bringIntoView()` + `requestFocus()`，不绑每秒轮询，避免打断手动滚动。
  - ALERTING「确认一次」/ WARNING「二次确认」按钮从执行态长 item 内移出，成为执行态之后的独立 `item`，挂 reveal + focus 修饰符。
  - 底栏右键 `Button` 包 `if (!imeVisible)`：键盘可见时不渲染右键。
  - 移除提醒分钟默认预填：删 `reminderDefaultMinutes`；`setReminderEnabled` 勾选不再灌默认值，`switchMode` 不再回填默认分钟。
- `scheduled/ScheduledBolusConfig.kt`：删 `reminderDefaultOffsetMs` 字段、`DEFAULT_REMINDER_OFFSET_MS` 常量、normalized 夹取、prefs 读取、JSON parse 项；`reminderMinOffsetMs` / `reminderMaxOffsetMs` / `reminderTtlMs` 保留。
- `PumppanPrefs.kt`：删 `KEY_SCHEDULED_REMINDER_DEFAULT_MS` 与 `scheduledReminderDefaultOffsetMs()` 读取函数（无对应 set）。
- `assets/pump-capabilities.json`：删 `scheduledReminderDefaultOffsetMs`。
- 测试 `ScheduledBolusConfigTest.kt`：同步删默认偏移断言/构造参数/JSON 字段。

**验证**
- `:mobile:compileReleaseKotlin` BUILD SUCCESSFUL；`:mobile:testDebugUnitTest` 全量通过（0 failures / 0 errors）。
- `:mobile:assembleRelease :wear:assembleRelease` BUILD SUCCESSFUL；APK 已覆盖 `D:\Programming\apk`（`mobile-release_pumppan.apk` / `wear-release_pumppan.apk`）。

**待观察（未改码，等下次截图）**
- 用户反馈「关掉确认后通知仍要求确认」。现场排查：`pumppan-scheduled-autosend=true`，当前链 DONE、`requireConfirmation=false`，设备无残留 4103 确认通知；新链起链读取开关方向正确，免确认模式状态机走 `NOTIFIED → SENDING`，不进 ALERTING/WARNING。逻辑核对无错，用户已顺手清掉旧通知。
- 注意边界：运行中链的 `requireConfirmation` 是启动快照，中途切开关**不回填**旧链；若后续确需「运行中跟随开关降级确认态」，再改状态机与通知撤销。

## 2026-12-01 通知体系收口：3001 并入常驻；提醒闹钟升 `setAlarmClock`；提醒并入进度通道

**背景与根因（真机 `4c49b224` / Android 14 MIUI，链 `94539d62`，0.05U×2 间隔 5min）**
- 3001 独立大剂量进度通知在 MIUI 被折叠，动作按钮收起态不渲染；常驻 id=1 与 3001 两套文案/动作并行。
- 4103 确认提醒息屏响铃+振动链路完整（STREAM_ALARM、振动 350ms 有 logcat 证据）；4121 事后提醒声音链路正常，但 `setExactAndAllowWhileIdle` 闹钟被 MIUI 待机批量延后约 2m21s（预定 14:59:27.438，15:01:48.933 才拉起进程、15:01:49.229 张贴）。App 已在 Doze 白名单、后台广播/前台服务 allow、PowerKeeper not Controlled，排除 Doze/缓存拦截。

**用户拍板**
1. 4121 提醒闹钟升级 `setAlarmClock`：准点不被压批，代价是系统时钟列表留一条提醒条目。
2. 3001 全方案并入常驻 id=1：进行中/终态都上常驻，常驻直接挂「取消大剂量」；延展进行时最多 3 按钮（取消延展、大剂量、临基）；3001 仅留临床兜底。
3. 4103 通道先维持现状，改 USAGE_NOTIFICATION 列待办，实在不行再升级级别。
4. 提醒不再单建通道，并入定时进度通道 `controlx2.scheduled.progress.v2`；旧 `reminder.v1` 转 legacy 启动清理。

**本轮落工作树（9 文件，未提交）**
- 桥 `bolus/BolusServiceNotice.kt`：新增不可变 `BolusNoticeAction`（icon/label/PendingIntent）、`BolusNoticeView`（title/body/bigText/ongoing/startedAtMillis/terminal/actions）；`setView` / `showTerminalView` / `noticeView` / `clear`；保留旧 `activeText / subtitle / hideBolusAction / setActive / onChange`。
- `bolus/PumppanBolusNotifier.kt`：不再 `notify(3001)`，改为组装视图推给桥。动作组装：UNKNOWN 未核对→核对(2043)；待确认取消→确认取消(2020)+继续输注(2041)；否则可取消→取消(2040)；非 ongoing→关闭(2042)；终态非 UNKNOWN 走 TTL。清空/临床接管/策略关闭/dismiss/已核对 dismissed 分支同步 `setView(null)`。
- `CommService.kt` `createNotification()`：读 `noticeView()` 覆盖常驻标题/正文，BigTextStyle；ongoing+startedAt 挂 chronometer；业务动作先加，再按 pref / `hideBolusAction` 追加 大剂量导航(2010)、临基导航(2011)。
- `scheduled/ScheduledBolusAlarms.kt`：REMINDER 改 `setAlarmClock(AlarmClockInfo(triggerAt, openPendingIntent), pending)`；移除 canExact / `setExactAndAllowWhileIdle` / `setAndAllowWhileIdle` 分支与 `android.os.Build` import。
- `scheduled/ScheduledBolusNotifications.kt`：`showReminder` 通道改 `PROGRESS_CHANNEL_ID`，删 `ensureReminderChannel()` / `REMINDER_CHANNEL_ID`；提醒通知 ID 仍 `REMINDER_ID_BASE+index`，TTL 走 config `reminderTtlMs`。
- `shared/.../NotificationRegistry.kt`：`SCHEDULED_REMINDER_CHANNEL_ID` 改名 `LEGACY_SCHEDULED_REMINDER_CHANNEL_ID` 归旧通道；`notifications/LegacyNotificationChannels.kt` LEGACY_IDS 纳入。
- strings：删除未再引用的 `scheduled_reminder_channel_name`（en/zh）；`scheduled_reminder_title` / `scheduled_reminder_text` 保留。

**验证**
- `:mobile:compileReleaseKotlin`、`:shared:compileReleaseKotlin`、`:wear:compileReleaseKotlin` BUILD SUCCESSFUL（仅既有 deprecation 警告）。
- `:mobile:testDebugUnitTest` 定向 bolus+scheduled 包：31 个测试类、349 tests，0 failures 0 errors。
- `:mobile:assembleRelease :wear:assembleRelease` BUILD SUCCESSFUL；APK 已覆盖 `D:\Programming\apk`（`mobile-release_pumppan.apk` / `wear-release_pumppan.apk`）。

**真机部分回归（2026-12-01，设备 4c49b224，链 3b6a9847，0.05U×2 间隔 5min，确认模式）**
- 常驻完成态视图「大剂量已完成 0.05 U」，动作=关闭通知+大剂量导航；全程无独立 3001 通知。
- 4102 进度「定时大剂量 · 第 2/2 笔」；4103 确认提醒 15:54:03 张贴并 buzzBeep，用户确认后撤销。
- 4121 REMINDER 经 `dumpsys alarm` 确认为 AlarmClock 类型（`Alarm clock:` 块 + showIntent）：triggerTime 16:01:05.390，+3ms 触发、+40ms 张贴（旧 `setExactAndAllowWhileIdle` 路径曾被延后 2m21s）；通知落进度通道 `controlx2.scheduled.progress.v2`、category=reminder，文案「第 2 笔：0.05 U，16:01」。
- 旧 `controlx2.scheduled.reminder.v1` 通道 mDeleted=true（启动清理生效）；链 DONE 后事后提醒闹钟未被终态清理。

**仍未真机覆盖（待补场景）**
- 双波延展进行中：**文案归属已真机验证（12-01）**——通知落「延后段正在输注」、app 细条落「延展正在输注」，未落回普通立即段；常驻 3 按钮（取消+大剂量+临基）与延展终态按腿收尾仍待下次。其余未覆盖：立即段输注中（大剂量导航隐藏、挂取消）；UNKNOWN 未核对（核对动作）；二次确认态（确认取消/继续输注）；临床失败接管（3100 独立、常驻视图清空）。0.05U 秒输，进行中常驻快照窗口太短，本轮未抓到「输注中」常驻视图。
- 待办：4103 确认通道 USAGE_NOTIFICATION 改法（本轮不落码）；若后续确认 alarm 流仍被压低再评估。

## 2026-11-30 定时链首响后整链清空：生命周期收口 + 只读诊断端点（根因待真机复现闭合）

**现象**：确认模式（`pumppan-scheduled-autosend=false`）下，绝对时刻与相对间隔两种编排都在**第一声提醒后整条定时链消失**；早期还能看到通知，后来连通知也被清掉。

**本轮已落工作树（release 定向单测、全量 `:mobile:testReleaseUnitTest :wear:testReleaseUnitTest`、`:mobile:assembleRelease :wear:assembleRelease` 均通过；改动尚未提交）**
- **生命周期归属修正（高嫌疑静态点）**：旧 `MainActivity.onCreate` 无条件调 `ScheduledBolusRuntime.resetAfterProcessDeath(this)`。同进程 Activity 重建、深链回前台、`setAlarmClock` 的 `showIntent` 或通知 `contentIntent` 再次拉起 Activity 时，会把内存链与通知一起清空。本轮：
  - `AndroidManifest.xml`：`MainActivity` 加 `android:launchMode="singleTop"`。
  - 闹钟 `showIntent`、通知 `contentIntent` 的 PendingIntent Intent 都补 `FLAG_ACTIVITY_SINGLE_TOP`。
  - `resetAfterProcessDeath()` 与 `BolusLedger.addStartObserver` 从 `MainActivity.onCreate` 移到 `PumppanApplication.onCreate`：**进程级只清理/订阅一次**，Activity 重建不再清链、不再重复注册观察者。
- **诊断日志**：`ScheduledBolusRuntime` 补进程启动清理、arm、abort、terminal 的 Timber 诊断（chainId/state/index/reason/dueAt）。
- **只读 HTTP 端点**：新增 `GET /api/scheduled/state`，返回内存链 `snapshot` 与 `plan`；空链两值用 `JSONObject.NULL`（旧 `JSONObject.put(name, null)` 会丢键，导致空链返回 `{}`）。`assets/openapi.json` 已补该路由条目。

**装机与基线核验（设备 `4c49b224`，2026-11-30 13:14）**
- release mobile/wear APK 已复制到 `D:\Programming\apk`；mobile 已 `adb install -r`。单任务内只剩一条 `MainActivity` 记录（singleTop 生效），合并/打包 Manifest 已确认该字段。
- `adb forward tcp:18282 tcp:18282` 后 `/api/scheduled/state` 可达；空链返回 `{"snapshot":null,"plan":null}`。当前 `autosend=false`，无活跃闹钟、无 4102/4103/4121 通知。
- wear APK 不能直装手机（`INSTALL_FAILED_MISSING_SHARED_LIBRARY`），需连手表安装。

**真机复现结论（2026-11-30 13:44–14:00，设备 `4c49b224`，PID 全程 9291 未重启）**
- 确认模式三笔各 0.05U、相对间隔 5/10 分钟、各挂 5 分钟提醒：首笔手动交出（回放 bolusId 7092）→ 第 2 笔 7093、第 3 笔 7094 均 COMPLETE，快照终态 `DONE`。链从 arm → ALERTING → 两次确认 → ARMED → SENDING → ACTIVE → 推进下一笔全程存活；logcat 无 `FOREIGN_BOLUS / TIMEOUT / GRACE / LINK_LOSS / abort` 记录，无进程重建。
- **旧包「首响后整链清空」在本包未复现**。已排除：同进程 Activity 重建误清（reset 已归 Application 进程级）、白名单回放误判（首笔 7092 未被判外来笔）。
- 杀进程后由闹钟唤醒**新进程**的边界：已拍板为**可接受低风险**，不做持久化恢复。用户已在 MIUI 锁定该 App（不被杀后台）；CGM 类软件本就需要常驻内存，该路径属异常边界。`SettingsSelfCheck.kt` 自检页已检测蓝牙、通知、电池优化白名单、省电模式；页脚提示厂商自启动/后台清理无公开 API，需在 ROM 内按「自启动」「后台运行」手动确认。

**后续笔「事后提醒」修复（本轮落代码，待真机复测）**
- 真机现象：第 2/3 笔的轻提醒通知（4121/4122）始终没出现；REMINDER 闹钟有排程痕迹但通知栏无提醒。
- 根因两处叠加（`ScheduledBolusRuntime.scheduleReminders`）：
  1. 每秒 UI `tick` → `scheduleNext` → `scheduleReminders`，每次先 `cancelReminders`（闹钟）+ `cancelReminderNotifications`（通知）；刚贴出的提醒通知 1 秒内被撤，提醒闹钟也每秒取消重排抖动。
  2. 相对模式提醒锚到本笔自己的开始证据；pending 笔 `startedAtMillis=null` 算不出时刻，开始前不排闹钟（事后提醒本就该在开始后排，此点保留为跳过语义）。
- 修复：
  - 新增内存表 `reminderArmedAtMillis`（下标 → 触发时刻）。`scheduleReminders` 改为幂等：只在闹钟确需安排时写一次；已贴出的提醒通知不在稳态调度路径撤销（靠自身 TTL / 用户清除）；锚点未知的 pending 笔先跳过，开始证据到来后下一次调度再排；已过期的事后提醒不补排。
  - 闹钟/通知的批量取消只保留在：进程启动清理、整链中止/终态、用户 dismiss、计划整体替换。`showReminder` 触发后从表中移除该下标。
  - **提醒口径（用户拍板 = B，事后提醒）**：相对模式「提醒 N 分钟」指**本笔开始输注之后 N 分钟**提醒——两笔链用于提醒进食，三笔链偏向提醒测餐后血糖；不做输注前提前预警。

- **二轮真机复测（14:30–14:43，链 `580d8362-64b0-4c66-9d40-1d1d1a82fcd4`，2 笔各 0.05U）**：第 2 笔 7096 COMPLETE、链 `DONE`，其 5 分钟事后提醒（due 14:40:11）始终未响；闹钟历史确认该 REMINDER 在终态收尾时被 `alarm_cancelled`，通知栏无 4121。
  - **根因**：终态收尾各分支（`onTerminal` / `onStartObservation` / `mutate` / `tick`）不分 `DONE` 与 `CHAIN_ABORTED`，一律 `clear reminderArmedAtMillis` + 撤提醒闹钟/通知，把还没到点的事后提醒一起取消。
  - **修复**：抽 `teardownTerminalAlarms(context, snapshot)`——主链闹钟一律撤；仅 `CHAIN_ABORTED` 才撤事后提醒闹钟/通知并清表。`DONE` 保留已开始笔的待触发提醒；`onTerminal` 正常完成分支先 `scheduleReminders` 补排尚未武装的提醒（小剂量可能在开始证据到来前就收到终态回执）。
  - **UI**：执行态完成行（首笔 / 后续笔）「已输注」后补注输注开始时刻（`startedAtForRowMillis`，文案 `scheduled_row_done_at`），不必再进通知页看流水；确认链清单行笔号列加宽（0.15→0.22）防「第 2 笔」折行。
  - 提交 `82e791ef`，release 包已装机 `4c49b224`；**提醒在 DONE 后保留并按点贴出，仍待本轮真机复测**。

**持久化口径（用户拍板，已闭合）**
- 安全原则不变：出任何问题（外来笔、权限失败、宽限超时、断连、泵中止等）**唯一动作是停止整条定时链**，绝不续发/补发后续胰岛素笔。
- **不做跨进程自动恢复/续跑，不补持久化预约**；持久化最多只给一条终止提示：「由于 XX 原因，定时输注已终止，请检查泵输注记录」（终态通知路径已具备）。进程被杀/重启后旧链与旧通知按现状清理，不重建预约。

**取证脚本（临时产物，不入库）**：`D:\Programming\temp\cx2-scheduled-snapshot.ps1 -Tag before|after`，输出 PID、`/api/scheduled/state`、定时闹钟（4100/4101/4121+）、定时通知（4102/4103/4121+）、Activity 栈与本进程定时/生命周期日志；需先 `adb forward tcp:18282 tcp:18282`。基线（13:27）：PID 9291，空链 `{"snapshot":null,"plan":null}`，无活跃定时闹钟/通知，单条 `MainActivity`。

## 2026-11-30 定时确认通知独立通道；主链闹钟改 `setAlarmClock`（上一轮）

**一句话**：本轮先不做勿扰/静音穿透；把定时链进度通知与两次确认通知拆开，主链确认/到点闹钟从 `setExactAndAllowWhileIdle` 改为 `setAlarmClock`，后续笔轻提醒仍保留普通精确闹钟。

**已落地**
- **通道拆分**：新增静默进度通道 `controlx2.scheduled.progress.v2`（通知 ID `4102`）与确认通道 `controlx2.scheduled.confirm.v1`（通知 ID `4103`）；旧混合通道 `controlx2.scheduled.alert.v1` 与更早的 `scheduled_bolus`、`controlx2.scheduled.progress.v1` 一样在 `PumppanApplication.onCreate` 启动时由 `LegacyNotificationChannels.deleteOnStartup` 删除。
- **通知归属**：`COUNTING`/`NOTIFIED`/`ARMED`/`SENDING`/`ACTIVE` 和终态摘要走进度通道，`PRIORITY_LOW`/`CATEGORY_STATUS`、无声音、无振动、无角标；`ALERTING`/`WARNING` 走确认通道，`PRIORITY_HIGH`/`CATEGORY_ALARM`，振动、灯光、闹钟音频流，`setOnlyAlertOnce(false)`，第一次/第二次确认动作分别挂对应状态；转入进度或终态时取消确认通知。
- **主链闹钟**：`ScheduledBolusAlarms.schedule` 改用 `AlarmManager.setAlarmClock(AlarmClockInfo, PendingIntent)`；`AlarmClockInfo.showIntent` 打开 `MainActivity` 并携带 `EXTRA_OPEN_SCHEDULED` 深链到定时标签。后续笔独立提醒仍用 `setExactAndAllowWhileIdle`，无精确权限时退回 `setAndAllowWhileIdle`。
- **本轮未做**：未申请 `ACCESS_NOTIFICATION_POLICY`，确认通道 `setBypassDnd(false)`；未加全屏意图、循环响铃前台服务或勿扰授权引导。

**验证**
- `:mobile:testDebugUnitTest`：**532 tests，0 failures，0 errors，0 skipped**；`:wear:testDebugUnitTest`：**7 tests，0 failures，0 errors，0 skipped**。
- `:mobile:assembleRelease :wear:assembleRelease`：`BUILD SUCCESSFUL`，257 actionable tasks（70 executed，3 from cache，184 up-to-date）。
- APK 已覆盖 `D:\Programming\apk`：
  - `mobile-release_pumppan.apk`：23,736,731 B，SHA-256 `6D74C7D43322F42A084CA54E0D346CCE53CB6BF93B4F5B1466166270838EC01E`。
  - `wear-release_pumppan.apk`：23,675,731 B，SHA-256 `6310100EB8BEADE455D814846F8684C7809D6CDE4F8B6AE1095EA796C045983B`。
  - wear APK 不能直装手机；`INSTALL_FAILED_MISSING_SHARED_LIBRARY: com.google.android.wearable` 为预期，需连手表安装。

**未做 / 待验**
- 真机待复测关闭自动发送后的两次确认流程：T−N 确认通知是否发声/振动/ heads-up，第一次确认后第二次确认是否重新提醒，未确认到点是否进入中止提示。
- 需用 `dumpsys notification --noredact` 核对确认通道 importance、声音、振动、`bypassDnd` 与 actions；MIUI 静音、振动、勿扰、同 ID 原地更新等场景本轮未连设备取证。
- 若新包仍听不到确认提醒，再评估全屏意图、勿扰访问检查、循环响铃前台服务；本轮按用户要求先不做穿透。

## 2026-11-29 定时链收口：纯内存链、独立提醒、深链回到新定时页

**一句话**：以现行新定时页为蓝本收口链式预约；活跃链只存在于进程内存，第 2/3 笔可挂独立「提醒」，旧实验编辑页删除，通知深链进入大剂量分区的「定时」标签。

**已落地**
- **活跃链纯内存**：App 崩溃、被杀、系统冻结或重启后不恢复、不补发、不续跑后续笔；启动只清理升级前遗留的链 JSON、诊断 prefs、闹钟、链通知与提醒通知。旧 `ScheduledBolusStore` 与 `ScheduledBolusStoreTest` 已删除。
- **独立提醒**：只挂第 2/3 笔；提醒是独立非胰岛素通知，不接确认、不发 `-98`、不计入 3 笔胰岛素链、不进预设。提醒复选框默认不勾选，未勾选时不显示提醒输入框；勾选相对提醒后才回填默认 +5 分钟，下限 +1 分钟、上限 120 分钟；勾选绝对提醒时时刻留空，填当天钟点且不得早于对应胰岛素笔；提醒通知响过后按 5 分钟 TTL 自动清除。
- **文案口径**：UI、渠道、通知标题与字段统一叫「提醒」/`Reminder`；不再使用「进食提醒」「用餐提醒」等用途名；残留的「实验/Experimental」定时链标注和未引用旧字符串已清理。
- **表单与深链**：剂量输入即时复用公共大剂量判定层，低于最小剂量、超上限、非步进整数倍时红框并在输入框上方显示错误；绝对模式收 4 位 `hhmm`，凑满显示 `HH:mm`；绝对模式隐藏底栏 `+` 存预设；旧 `ScheduledBolusEditor.kt` 删除，通知点击进入 `BolusV2Section` 的 `BolusTab.SCHEDULED`。
- **配置与清理**：提醒默认/下限/上限/TTL 已进 `pump-capabilities.json`、`PumppanPrefs` 与 `ScheduledBolusConfig`；Manifest 移除未配合 boot 接收器使用的 `RECEIVE_BOOT_COMPLETED`，`ScheduledBolusReceiver` 仍注册。

**验证**
- `:mobile:testDebugUnitTest :wear:testDebugUnitTest`：mobile **532 tests，0 failures，0 errors，0 skipped**；wear **7 tests，0 failures，0 errors，0 skipped**。
- `:mobile:assembleRelease :wear:assembleRelease`：`BUILD SUCCESSFUL`，257 actionable tasks。
- 真机（设备 `4c49b224`，22101320C）复验：`0.01` U 触发红框且错误文案位于输入框上方；两条后续笔提醒默认未勾选且不显示输入框；勾选相对提醒后出现分钟框并填入 `5`，取消勾选后清空；绝对模式勾选提醒后时刻框为空；切回相对模式时已勾选提醒回填默认 `5` 分钟。
- APK 已覆盖 `D:\Programming\apk`：
  - `mobile-release_pumppan.apk`：23,736,243 B，SHA-256 `3CB8CE8E57B6D7DAB21A8C6612F0CB99C1167F73B8F0EED1AF6235B41A1444EA`。
  - `wear-release_pumppan.apk`：23,675,731 B，SHA-256 `3CA9EA4C82B65B100C2535E0D3BAC0E3EF34A4FB0E5021B5D6427BB43BA0D4A5`。
  - wear APK 不能直装手机；`INSTALL_FAILED_MISSING_SHARED_LIBRARY: com.google.android.wearable` 为预期，需连手表安装。

**未做 / 待验**
- 通知渠道与级别拆分先不锁死；链状态通知与提醒通知在 MIUI 上的折叠、声音、振动和操作繁琐程度，需真机观察后再调。
- 首笔绝对钟点的后台等待、自动 preflight、到点自动发首笔闭环本轮未做；首笔仍由用户在场点「执行」。
- `#63` 定时预设单列卡片已在 12-02 落地；普通预设 2 列卡片整理与定时卡片真机排版复核仍留待后续。
- 下文 2026-11-26 及更早快照中提到 `ScheduledBolusStoreTest` 的记录是历史状态，不代表当前代码仍有该测试。

## 2026-11-28 大剂量/校准 UI 第一批收口

**一句话**：第一批 1–6 已落代码并出 release 包；#7 预设页完整卡片拆分明确不做，`#63` 仍留待后续。

**已完成**
- 大剂量页底部无效预设提示居中并占满宽度。
- 定时第二/三笔输入：剂量框在前，间隔/时间框在后；首笔仍只有剂量框。
- 移除校准页“5 分钟指血确认”勾选：UI 状态、规则闸门、配置键、JSON 解析、中英文案与对应测试一并删除。
- 向导清空口径：保留 canonical BG、单位与锁定；清掉碳水/血糖文本、结果、改写剂量、BG 来源与时间戳。
- 计算血糖次序：显式 BG 优先；BG 为空才使用可用 SGV；两者都不可用时校正段按无血糖处理。结果页只显示血糖值，不再冻结来源/时间；输入预填辅助文案仍保留来源/时间信息。
- 定时预设 chip 从定时页迁到预设页：预设页只做跳转/回调，定时页复用既有表单、覆盖确认弹窗与管理弹层；定时功能隐藏或链运行中不展示这些 chip。

**验证**
- `:mobile:assembleRelease :wear:assembleRelease`：`BUILD SUCCESSFUL`，3m11s，257 actionable tasks。
- `:mobile:testDebugUnitTest :wear:testDebugUnitTest`：`BUILD SUCCESSFUL`，3m8s，136 actionable tasks。
- APK 已覆盖 `D:\Programming\apk`：
  - `mobile-release_pumppan.apk`：23,733,535 B，SHA-256 `55FAD9DB5279969B821DF2FFD038277DE785ADD5E439F9BE3E06CDA878BE804D`。
  - `wear-release_pumppan.apk`：23,675,735 B，SHA-256 `AAC8F9C657A1329144BA3931BAC6B110709235E8E3F1456FBEB2D7CA3D31C7F0`。
- 源码/字符串提交 `b3c01636` 已推 Gitee `i18n-origin/pumppan`。

**未做 / 待验**
- `#63`：预设页普通/定时两张卡片完整拆分、定时预设整行展示、功能关闭时隐藏定时卡片、窗口可滚动、复用修改/删除/应用；本批只迁移 chip，不做半成品卡片重构。
- 迁移后的短按套用、长按管理、覆盖确认弹窗尚未真机验收。
- `#31`、`#39`、`#44`、`#58`、`#59`、`#60` 等仍按下方待办表推进。

## 2026-11-26 深夜 欠账收口第二批（历史快照）

**一句话**：两项“登记了但没人接”的欠账收口——`DIAG-TEMP` 临时诊断包整体下线、三个上游无应答的查询 topic 停登记；保留可恢复材料，不删历史。

- **DIAG-TEMP 下线（DIAG-01）**：
  - 删除源码包 `mobile/src/main/java/com/pumppan/controlx2/diag/`（`DiagScreen.kt`、`DiagExport.kt`）与 `shared/src/main/java/com/jwoglom/controlx2/shared/diag/`（`DiagMonitor.kt`，1087 行）。
  - 接线全部注释保留：`PumppanApplication` 的 `initialize`、`DebugTree.onLogLine`、`CommService` 六处服务/前后台/退出事件、`PumpCommHandler` 的收发/连接/重连/写失败探针（16 处）、`DangerousCommands` 的开关与监控入口、`Landing` 的 `LandingSection.DIAG` 枚举/渲染/父级分支。
  - HTTP 侧：`/api/diag/*` 六条路由注释下线；`handleDiagState/Mark/Files/Incident/Live` 五个处理器块注释保留；未动同一文件里的 `/api/query/*` 处理器。
  - 恢复方式：从 git 历史取回两个包，按 `DIAG-TEMP` 注释标记逐处取消注释即可；无数据迁移、无 schema 变更。
- **三个查询 topic 停登记（QR-10）**：`ACTIONS`、`HOME_MIRROR`、`STATUS_BATCH` 在 `forDomain` 里始终没有分支、上游也没有对应应答，先从 `base.json.topics` 删除，`QueryPolicyLoader.DEFAULT_TOPICS` 同步删除并留注释；`BOLUS_CHANGE` 事件只保留 `BOLUS_OUTCOME`。原频率/优先级值见 git 历史，恢复时按需重登记并先在 `forDomain` 建分支。
- **验证**：`:mobile:compileReleaseKotlin` 通过；`:mobile:testReleaseUnitTest` 全量通过；`:mobile:assembleRelease :wear:assembleRelease` 通过；APK 已覆盖 `D:\Programming\apk`。
- **未动/下一批**：`BolusLimits.Default` 仍作为约 25 处默认参数（漏传会静默回落 25U）；12 个页面各有一份 `waitForLoaded()`；`DIAG-TEMP` 相关 `strings.xml` 文案暂留未删。

## 2026-11-26 待办总表（当前唯一口径，其他章节的“待办”均为历史快照）

> 状态来源：系统任务列表 + 当前代码复核（HEAD `98c87053`）。标「真机」的必须有设备/活跃 CGM 才能推进；标「代码」的不依赖硬件。

### A. 代码收口（不依赖真机）

| 项 | 现状 | 下一步 | 关联 |
|---|---|---|---|
| 查询域参数与 topic 收口 | 死配置已删、adaptive 已外置、三个无应答 topic 已停登记 | 无新增；恢复 topic 前先在 `forDomain` 建分支 | QR-08/09/10 |
| `BolusLimits.Default` 默认参数 | 仍约 25 处；漏传会静默回落 25U | 清零默认参数，编译期暴露漏传 | O1、W3.3 |
| `waitForLoaded()` 重复 | 12 个页面各一份 | 抽 `FirstPaintLoader`，行为等价替换 | O5、W2.3 |
| 双路由 / DataStore 写者契约 | 归属表已冻结，`TO_SERVER_SET_PAIRING_CODE` 的 Service 空分支仍在 | 语义稳定后再抽 Router；空分支随后删除 | G2、W2.1/2.2 |
| 配置 loader 统一 | 四套 loader 并存 | 统一 `PolicyJsonReader`；`PumpCapabilities` 改动须重跑安全判据 | W3.2 |
| 大剂量 V2 双轨退出 | `bolusUiV2` 默认仍非全量切换 | V2 默认开启 → 真机回归 → 删 legacy | W3.4 |
| 通知 renderer 收口 | `NotificationRegistry` 已在，8 处通道创建未统一 | renderer 只取 registry 常量，不改已发布 ID | O6、W3.5 |
| 危险指令口令闸 | 未做 | 调试期结束后最后做，明文常量 | W4.1 |
| `DIAG-TEMP` 残留文案 | 代码/路由已注释，`settings_diag_*` 仍在资源里 | 确认无恢复需求后删中英文案 | DIAG-01 |
| 查询器 Q5–Q7 真机项 | 参数已可配，但退避/预热/断连未逐项计时 | 装最新包按 `查询器改造-推进计划.md` §8.5 跑 | QR-01/QR-06 |
| CGM 域节奏 | 设计改为事件驱动 + 15 分钟轮询保底，60s 方案已作废（QR-11）；代码仍 300s | 把 `CGM.intervalMs/floorIntervalMs` 改为 900000，补策略测试；页面轴双发另测 | QR-11 |
| `#63` 预设页卡片拆分 | 本批仅把定时预设 chip 迁到预设页；普通/定时仍是同一预设区 | 后续再做两张卡片、整行展示、功能关闭隐藏定时卡片与滚动；不在本批做半成品重构 | #63 |
| 血糖/事件数据落地底座 | 规划稿 `docs/feature/血糖与治疗事件数据落地-计划.md`：现状仅一张原始历史表，SGV/BG/大剂量/碳水/模式字段封在 `cargo`，DataStore 全内存；倾向路线 A（查询时解析派生，不建表） | 先补 `[min,max]` 时间区间 DAO；再做 SGV/BG/bolus/碳水/模式段归一化派生层；结构化表（路线 B）仅当本地录入/性能/跨泵三条件之一触发 | 计划 §4/§8 |

### B. 真机 / 设备依赖

| 任务 | 内容 | 前置 / 说明 |
|---|---|---|
| #58 | X2 + G7 CGM 校准真机验证并定稿闸门 | 需活跃 CGM；成功保持开放，失败删 X2 分支 |
| #60 | 校准页探头型号来源确认 | 需活跃会话；X2 依赖 `DailyStatusHistoryLog`，早于会话启动会标“可能来自上一次会话” |
| #46 | 新 CGM 真机验收 | CGM 状态链路 #41 已收口；等新传感器 |
| #52 | 11C 终止性提示复现与去重 | 需复现 `Failed Sensor (11C)`；已有截图证据 |
| #32 | D20/P7：0.2–0.9 U/hr 写回 | 已证伪 1.0 库下限：X2 接受 0.95；0.2/0.5 被其他 Personal Profile 最高 0.95 挡住 | 把所有 Profile 最高段降到目标值后复测 0.2/0.5 |
| #33 | Mobi：D17/P9 LoadStatus 0x14/0x15 | 需 Mobi 设备 |
| #31 | 定时链通知到点发声 / 终态保留 | **代码已落地**：4103 确认响铃、4121 事后提醒升 `setAlarmClock` 准点派发、完成行补输注开始时刻（`6a8af40e`/`82e791ef`/`6aa809d4`）；仅剩延展/UNKNOWN/临床接管等真机场景回归 | 随通知常驻合并回归一并验 |
| #39 | 大剂量执行收口（手动/定时共用执行层） | 已拍板，待排期；前置是当前链真机复现 |
| #59 | 定时大剂量文案与体验细化 | **部分落地**：确认按钮定位聚焦、键盘只藏右键、去 5 分钟预设（`432f52f8`）；剩文案/完成时间/页面细节，不改执行语义 |
| #44 | CGM 图表收尾 | 图例 / 图层开关；`PumpClock` 时间线对齐已落代码；不含 TIR/预测线 |
| #53 | 历史补拉自适应 | 真机观察补拉节拍后再定 |
| #29 | 跟进上游 PR：controlX2 #167/#168、pumpX2 #200/#201 | 试探性提交；观察 3 周期上游零 review/无推进；#168 已部分实现，CI 红灯为既有 DST 测试。已定独立维护，PR 暂留不关闭，不催不改（见 §1 上游 PR/GitHub 口径） |
| 通知常驻合并回归 | 3001 并入常驻 id=1 后真机验：普通进行/完成；双波延展进行中文案已验（12-01 通知「延后段正在输注」、细条「延展正在输注」，归属正确）；仍待：延展常驻 3 按钮（取消+大剂量+临基）、延展终态按腿收尾、立即段隐藏大剂量导航、UNKNOWN 核对、二次确认态、临床失败接管（3100 独立、常驻视图清空）；4121 提醒走 AlarmClockInfo 准点拉起、落进度通道。完成后常驻残留「输注中」视图不回落的缺陷已修（`98c87053`） | 代码已落并出包装机；待补上述延展按钮/终态、UNKNOWN/临床场景真机 |
| 4103 确认通道级别 | 本轮维持 USAGE_ALARM / CATEGORY_ALARM；若后续确认 alarm 流仍被压低，再评估改 USAGE_NOTIFICATION | 本轮不落码，仅挂待办 |
| 免确认开关后仍要求确认 | 新链起链读 prefs 方向核对无误；运行中链确认模式是启动快照、中途切开关不回填旧链，为主要嫌疑；用户已清旧通知，先不落码 | 等下次带截图，区分旧链快照不跟随还是新链误进确认态 |

### C. 明确不做 / 已关闭

- TIR 多日汇总：2026-11-26 放弃，`#42/#54` 关闭；`TIR多日汇总-远期目标.md` 仅留历史。
- 自定义折叠通知 / RemoteViews：否决，继续用原生通知。
- 为 CGM 校准做运行时开关、把校准并入大剂量向导：否决。
- 接 `states.skipCiqTopicsWhenClosedLoopOff`：不接，避免闭环关闭时设置页读不到状态。
- CIQ 功能开发：不做，只做共存检查。

## 2026-11-26 深夜 欠账收口第一批（先读）

**一句话**：从“加大功能”切到“阶段收尾”，先把留到大局已定的纯逻辑欠账开始还；本批不动大剂量通知、不碰 TIR、不改 CIQ 行为。

- **死配置清理（QR-08）**：`freshness`、`budget`、`states.visibilityDebounceMs/bolusSessionPollMs/extendedSessionPollMs`、`switches.periodicEnabled/pageRefreshEnabled/backfillEnabled` 全部删除。保留 `states.skipCiqTopicsWhenClosedLoopOff`，按 11-26 结论不接线。
- **节拍外置（QR-09）**：`SettingsQueryBackoff` 的 60s / 900s / 2 次 / 30s 已迁到 `base.json` 的 `default.adaptive`；`QueryPolicyLoader` 负责范围校验，加载失败回落同一组默认值。以后调节拍只改 JSON。
- **查询域依赖下沉（ARCH-01）**：`QueryDomainRequests` 不再 import `presentation.screens.sections`；首页第二/三档、CGM 页、闭环设置页、档案页的命令清单都回到 query 层。泵版本与 CGM 门控由 `QueryContext` 在调用点注入，`QueryCoordinator` 通过 `contextProvider` 每次取最新值。
- **HTTP 安全门（SEC-01）**：删除空实现的 `POST /api/pump/debug-write-bt-characteristic`（连同 OpenAPI 条目）；`POST /api/pump/messages`、`POST /api/comm/messages` 补 `unsafeEndpointsBlocked()`。`unsafe-raw-commands` 默认值未改。
- **验证**：`:mobile:compileReleaseKotlin` 通过；`:mobile:testReleaseUnitTest` 全量通过。已提交并推 Gitee。
- **未动/下一批**：`BolusLimits.Default` 仍作为约 25 处默认参数（漏传会静默回落 25U）；12 个页面各有一份 `waitForLoaded()`。`ACTIONS/HOME_MIRROR/STATUS_BATCH` 与 `DIAG-TEMP` 已在第二批处理。

**一句话**：本阶段不再新增大功能；按“大剂量收尾 → CGM 图表先做 → 统一收口”的顺序推进。大剂量通知与两次确认纳入当前轮（覆盖旧“#31 后置”口径），TIR 方向已放弃（#42/#54 关闭）；CIQ 不改行为，只确认和查询器不打架。

**当前执行顺序（2026-11-26 用户定，覆盖下文旧口径）**
1. **大剂量 V2 收尾**：先跑通定时链通知（T−N / 到点 / 终态“完成于 HH:mm”）与确认模式两次确认；已真机通过的 2 笔链调度/锁定不重做。
2. **CGM 图表先出可用版本**（#44：图例、图层开关、空态/断点、时间线）；完成并出稳定包后再装唯一 G7 探头，把 #46/#58/#60/#52 合并到同一个探头窗口验收；探头期内冻结 UI 改动，只修阻断问题。
3. **统一收口**：最后做 #39 大剂量执行层（手动/定时共用）与残余清理，不提前插队。

**CIQ 边界与共存结论（只读核对，无代码改动）**
- CIQ 的控制闭环全在泵本体，App 只读状态、给大剂量向导喂参数；上游 `ControlIQSettingsActions` 的读取/写入已完整，不重做。
- 查询器已有两个读域：`CONTROL_IQ` 300s 保底（闭环开关/工作态）、`CONTROL_IQ_SETTINGS` 60s 且仅设置页可见（闭环参数 + 睡眠时段）。设置页同时保留首帧/下拉直发，`onStart` 订阅、`onStop` 退订。
- `ControlIQInfoV2Request` 同时出现在 `PUMP_STATE` 与 `CONTROL_IQ`，但端口对同 opCode 有 `THROTTLED / DUPLICATE / IN_FLIGHT` 去重，不会重复下发；不会和新的查询调度抢链路。
- CIQ 写操作仍走页面自己的 `ChangeControlIQSettingsRequest` / `SetSleepScheduleRequest`，查询器只读不写；不存在查询器自动改 CIQ 配置的路径。
- `states.skipCiqTopicsWhenClosedLoopOff` 目前只有配置项、没有消费者，实际不生效。**不要接**：接上会在闭环关闭时停止读 CIQ 状态，设置页反而读不到当前值；保持现状即可。
- 结论：CIQ 不需要按“大功能”推进，工作量就是上面这几条共存约束；后续只在 #44/#59 这类收尾里做文案/展示，不动控制语义。

**追加：CommService 冷启动 FGS ANR 修复**
- 真机 19:25 的死亡不是资源解析：`dumpsys activity exit-info` 为 `reason=6 (ANR)`，描述是 `Context.startForegroundService() did not then call Service.startForeground()`，ServiceRecord 指向 `CommService`；同一进程的 `main` 线程已回到 `epoll_wait`，属于启动阶段超过 5 秒。
- 旧顺序在 `onCreate` 里先做 Timber、消息总线、HTTP 调试服务、PumpCommHandler，再在 `onStartCommand` 里 `updateNotification()`；安装后首轮冷启动类加载多，容易卡过 5 秒。
- 修正：`onCreate` 的 `super.onCreate()` 之后立刻用最小通知 `startForeground()`，只依赖字符串/图标/通知通道，不读泵型号、不解析能力 JSON、不挂按钮；完整通知仍由 `onStartCommand` 的 `updateNotification("Initializing...")` 接管。TOS 未接受或服务关闭时补 `stopSelf()`，避免留下孤儿前台通知。
- 验证：真机冷启动两次，从 `Launched service must call startForeground()` 到 `Service called startForeground()` 分别为 1.76s、1.22s；无新增 ANR/崩溃退出，泵能正常连上。
- 提交 `f8d67dd2` 已推 Gitee `i18n-origin/pumppan`；mobile+wear release 已重编并覆盖 `D:\Programming\apk`。

**本轮已完成**
- 中文文案统一：`notification_enums.xml` 的“变送器”统一为“发射器”；“低校准错误警报 / 高校准错误警报”改为“校准误差偏低 / 偏高警报”。
- 通知页文案：`正在关通知`→`正在关闭通知`；`关`→`关闭`；DIY 免责文案从口语“俺是 DIY 开发者…”改为“本应用为 DIY 开源项目，无法代为处理；请联系 Tandem 技术支持并提供上方代码。”。
- 校准页：`无读数时间`→`暂无读数`；来源文案改为“最近一条日状态日志（可能来自上一次会话）”。
- 定时大剂量：统一“预约大剂量”→“定时大剂量”；`第 N 笔该输注了`→`第 N 笔已到输注时间`；`整链作废`→`本次定时大剂量将取消`；`已发起`→`已启动`；设置页副文案“首笔手动，链最多 3 笔”→“首笔手动触发，最多连续 3 笔”。
- 任务口径：`#41` 三源不同步按“不同层、非缺陷”关闭；`#57` 已用 `cgmReadingAt` 判新鲜度，关闭；`#42/#54` TIR 方向删除；`#31` 纳入当前大剂量收尾轮。

**验证**
- XML 解析通过；`:mobile:assembleRelease` 通过（45s，203 tasks）。
- `aapt dump --values resources` 确认 APK 中文资源已是新文案，旧词“变送器 / 高校准错误 / 低校准错误 / 无读数时间”均未命中。
- APK 已覆盖 `D:\Programming\apk\controlX2-mobile-release.apk`（23,767,314 B，2026-11-26 19:23:52），`adb install -r` 成功；`4c49b224` 启动首页正常，无资源解析崩溃。
- 提交 `007a1fbd` 已推 Gitee `i18n-origin/pumppan`。

**仍未做（按 2026-11-26 新顺序）**
- 大剂量第一优先：`#31` 定时链通知到点发声 / 终态保留；`#59` 定时大剂量文案与完成时间/页面细节；确认模式两次确认真机跑通。
- CGM 第二优先：`#44` 图表先出可用版本（图例、图层开关、空态/断点；不含 TIR/预测线）；之后同一探头窗口做 `#46` 新 CGM 验收、`#58/#60` X2+G7 校准与探头来源、`#52` 11C 复现。
- 最后统一收口：`#39` 大剂量执行层；`#53` 历史补拉自适应等残余项排在其后。

## 2026-11-26 晚 定时大剂量阶段性收尾（前一批，先读）

**一句话**：用户真机连续执行 2 笔定时大剂量，未发现逻辑错误；三阶段主体按当前实现阶段收尾，剩余只做文案/体验细化与通知到点能力，不再改执行语义。

**收尾口径**
- 2 笔真机已验证：执行、锁定、后续笔完成均无逻辑错误；不再重做链式调度/锁定/应用逻辑。
- 剩余项只做“细化 + 文案”：统一术语、按钮/状态文案、完成时间展示与页面细节；不新增控制路径。
- 未纳入本阶段、仍独立待办：大剂量执行收口架构（#39，按新顺序放最后统一收）。定时链通知 #31 已转入当前大剂量收尾轮。阶段收尾不等于这些完成。
- 若后续细化发现语义缺口，按新缺陷另开任务，不把“文案改动”扩成链路重构。

## 2026-11-26 傍晚 CGM 校准独立页（真机 UI 已修，晚上回来读这一节）

**一句话**：控制页 → CGM 设置 → 新增“校准 CGM”独立页；单位换算/锁定复用全局，X2 校准已先开放，但活跃会话真机校准、以及“校准 BG 高于目标时是否合并校正大剂量”尚未验证。

**已完成**
- 入口：`Actions.kt` 的 CGM 设置行进入 `CGMActions.kt`；CGM 设置页头部增加“校准 CGM”，路由到隐藏分区 `LandingSection.CGM_CALIBRATION`，返回 `CGM_ACTIONS`。
- 页面：`presentation/screens/sections/CGMCalibration.kt`；先显示探头型号/会话状态/来源，再显示当前 SGV（随单位切换）、趋势箭头/读数年龄/变化率、mmol/mg/dL 切换+锁定、指血 BG、5 分钟确认、问题列表、执行按钮。
- 探头判断：Mobi 优先 `CgmStatusV2Response` / `CGMStatusCResponse`；X2 没有状态型号，退回最近 `DailyStatusHistoryLog`，早于会话启动的记录标“可能来自上一次会话”；无证据则 `UNKNOWN` 禁止执行。规则在 `CGMCalibrationRules.kt`。
- 单位复用：`GlucoseConverter` 统一 `MGDL_PER_MMOL=18.0` + `parseToMgdl`；`Prefs.glucose-unit-locked` 管锁定；共享组件 `presentation/components/input/GlucoseUnitToggle.kt`。没有另建一套向导单位偏好。
- 配置：`pump-capabilities.json` 的 `wizard.cgmCalibration` 管支持型号、BG/SGV 40–400、SGV 5 分钟、趋势 2 mg/dL/min、15 秒回包超时；业务层不写死数值。
- 下发：先取新鲜 `TimeSinceResetResponse`，再发 `RemoteBgEntryRequest(bg, useForCgmCalibration=true, MANUAL, REMOTE, pumpTime, bolusId=0)`；只认 `!cached` 的泵时间/回包，缓存回包不当成本次成功。

**X2 闸门现状**
- 全局 `canControlPump` 仍是 `model == MOBI`，X2 其他控制项保持只读；只新增 `cgmCalibrationControlSupported(model)`，对 X2 单独放开 CGM 校准这一条路径。
- 用户 2026-11-26 拍板：先开放，抓住下次活跃 G6/G7 会话实测；不做运行时开关。测试成功保持开放；失败就直接删掉 X2 分支、写死“不支持”，页面提示到泵本体操作。

**证据边界（不要当成已验证）**
- 目前只有 G7 的真实抓包证明 `RemoteBgEntryRequest(169/170, true, MANUAL, REMOTE, pumpTime, 0)` 的 cargo；G6 是否同一路径、2 Plus 是否支持、X2 活跃会话是否接受，均无真机证据。
- 泵未启动 CGM 时曾确认泵不会直接拒绝校正指令；这只证明“通道没被硬拒”，不能证明活跃会话下真正写入校准。
- 当前代码是纯校准，没有发 `BolusPermissionRequest` / `InitiateBolusRequest`。`RemoteBgEntryRequest` 只有 BG、校准位、录入类型、来源、泵时间、bolusId，没有剂量字段；如果官方 App 一步完成“校准+校正大剂量”，更可能是泵端根据 BG 弹校正建议，或官方走多步，需抓包确认。
- 待测矩阵（#58）：①X2 是否接受校准并更新时间戳；②BG 低于/等于/高于目标三组，泵是否弹校正页、是否自动输注、是否出现 bolusId、IOB/history 是否有大剂量；③同时抓 `RemoteBgEntryRequest/Response`、`CurrentBolusStatus`、IOB、history log。若 X2 只校准、不合并校正，页面不得宣称合并，后续再决定是否补“去大剂量”入口。

**验证与产物**
- `CGMCalibrationRulesTest` 16 条通过；`:mobile:testReleaseUnitTest` 全量 522 条、0 failures；`:mobile:compileReleaseKotlin`、`:mobile:assembleRelease` 通过。
- 提交：`85e3d9eb`（独立页 + 共享单位 + 规则/测试）、`41a39d84`（X2 校准先开放）、`7a39a333`（真机 UI 崩溃与入口文案修复，并修正“无会话开始时间”时来源误标为本次会话）；均已推 Gitee `i18n-origin/pumppan`。
- APK 已重建并覆盖 `D:\Programming\apk\controlX2-mobile-release.apk`；wear APK 未重编，仍为上一版。
- 真机 `4c49b224` × X2 `***627` 已走通：CGM 设置页顶部改为“此型号（t:slim X2）仅支持 CGM 校准；启动或停止传感器请到泵本体操作。”；点击“校准 CGM”不再崩溃；无活跃会话时 SGV 显示 `--` 而不是 `0.0`，来源标为“最近日状态日志（可能来自上一次会话）”，问题列表三闸门正常。
- 仍未做：活跃 G6/G7 会话下真正执行校准；“校准 BG 高于目标时是否合并校正大剂量”的真机抓包。以上留到下次有 CGM 时。

## 2026-11-26 首页 TIR 排布完成 + CGM 状态待办（前一批，先读）

**已完成**
- 首页双卡最终为 **45:55**（左卡略宽）；右卡 IOB/TIR 各占一行，数值 26sp、整组“数值 + 短标签”贴右边缘，标签固定宽 34dp，数值位数变化只向左扩展，不再推挤标签；单位为紧凑的 `0.16U`。真机 `4c49b224` 验证 `100%` 不再被拆开或与 IOB 重叠。
- 提交 `2a47ecff` 已推 Gitee `i18n-origin/pumppan`；release mobile + wear 已产出，mobile 已覆盖安装，APK 在 `D:\Programming\apk\controlX2-{mobile,wear}-release.apk`。
- Roborazzi golden 已按 45:55 与 26sp 重录（Dashboard / Hero Row / TherapyMetrics 相关快照），Preview 名称改为 `Hero Row — 45:55`。

**本次待办（先修 CGM 状态链路，TIR 押后；前 3 项修完再装新 CGM）**
1. **CGM 三源不同步（#41）**：手动清告警后 `HomeScreenMirror` 仍报 `FAILED_SENSOR`，type 370 没有新的 `CgmAlertCleared`。告警位、泵首页图标、历史日志三者不可互相当作“故障已解除”的证据；App 不得按“停止一段时间自动静默”做逻辑，需定义可信状态源与优先级。
   **已核实（2026-11-26，只读代码）**：三源本来就不同层，原逻辑方向正确。通知页用 `CGMAlertStatusResponse` 活跃告警位图；泵首页图标用 `HomeScreenMirrorResponse.cgmAlertIcon`，是当前 CGM 图标/故障态，不是 session 状态；手动消除只写 Dex `type 371 CgmAlertAckDexHistoryLog`（`ackSource=USER`），不写 `type 370 CgmAlertClearedDexHistoryLog`。因此“type 370 无新 cleared”属预期，不是缺陷；应查 type 371 验证。CGM 是否在用的权威源是 `CGMStatusResponse.sessionState`（Mobi 为 `CgmStatusV2Response`），App 存在 `cgmSessionState`。`HomeScreenMirrorResponse.cgmDisplayData`（raw[8]）是独立布尔，App 当前完全未消费，更像首页图表/数据展示开关，不能拿来判 active。
2. **泵 CGM 图表模式与开关（#44）**：泵一旦启动过 CGM，即使无 sensor active 仍保持带图表模式，需较长时间或关机储存才恢复；App 不应跟随该模式判断 CGM 在运行。**2026-11-26 口径已定**：保留设置页现有三个开关（CGM 图表 / 传感器卡 / 同步条）由用户手动控制，不新增自动隐藏或“请去切换”提示；Mobi 逻辑首页已过真机，只处理 X2 特有差异。
3. **空白 SensorInfoCard（#43）**：`cgmSessionState == null` 且传感器卡开关开启时，首页会渲染一张只有底色的空白卡。**2026-11-26 口径已定**：不隐藏整卡；`STOPPED` 与尚未收到 `CGMStatusResponse` 的 `null` 统一显示 `cgm_no_cgm_sensor_active`（“无激活的 CGM 传感器”）。`SensorInfoCard.kt` 已按此修改，`:mobile:compileReleaseKotlin` 通过。
4. **新 CGM 真机（#46）**：以上三项修完并出稳定 release 后，安装新 sensor 做端到端验收，同时开始累计足够 CGM 数据。
5. **TIR 归位（#42，押后）**：当前只取最近 288 条 CGM 历史，未判断 `cgmSessionState`；无活跃 CGM 时仍可能显示 `100%`。改法是非 `ACTIVE` 时显示 `--` 或隐藏，并给历史窗口加时间上限。**今天这颗 CGM 不到 1 小时就失效，数据量不足以验证 TIR，等 #46 采到足够数据后再做效果验证；不阻塞新 CGM 装机。**
6. **CGM 图表完成度（#44 延伸，2026-11-26 只读核实 + 用户口径）**：`VicoCgmChart.kt` 主体已实现 CGM 折线、Bolus / Basal / Carb / Mode 图层、hover、3/6/12/24h 切换和断点分段，并非从零未做。真正未接线的是：`ChartLegend` 已定义但卡片未调用；`calculateTimeInRange` 已定义但首页卡片未使用（TIR 仍押后）；Phase 4 的图层开关（basal/bolus/carbs 显隐）未实现。**预测线明确先不做**（代码中也没有 prediction/forecast）。**数据完整性口径**：不把当前 `cgmReading` 补成最后一个点；CGM 发射器缓存会在泵-CGM 重连后回传缺失历史（早期版本约 2 小时，新版本更长），只有超过发射器缓存才真正丢失。图表只消费历史，不做补点/插值；需要做的只是时间线对齐——工作树已用 `PumpClock` 把历史时间戳换算到手机时间线（已提交）。泵-App 的约 5 分钟显示延迟归查询器事件驱动解决（目标几十毫秒），不在图表层补偿。收尾范围因此缩为：图例、图层开关、空态/断点 + 时间线对齐，不含 TIR 与预测线。

## 2026-11-25 定时链三阶段 + 滚动锁定校验（历史，当前状态见顶部 11-26）

**一句话**：定时大剂量按“输入 → 校验展示 → 执行后应用”三阶段拆开。第一笔执行后不再参与校验；未执行笔按真实锚点滚动校验，进入 T−2 分钟锁定期后剂量和时间都不能再改，后续未锁定笔仍可单独修改；已锁定的笔不能通过“改成更晚时刻”解锁。

**三阶段 UI**
- 第 1 步输入：底栏 `[取消][+][下一步]`；输入只写表单草稿，不写运行时。点“下一步”仅 `buildPlan + validate`，通过后展示定时链，不发首笔。
- 第 2 步校验展示：底栏 `[上一步][+][执行]`；左键“上一步”只退出确认页并保留表单，不取消草稿。
- 第 3 步执行后：点“执行”立即发首笔并锁定已执行笔；底栏 `[取消][+][应用]`。未锁定后续笔可改剂量/时间，点“应用”统一复检后落链；有 issue 不落盘，无改动“应用”置灰。
- 终态：整链执行完显示“完成”。

**滚动校验口径**
- `snapshot.index` 之后的笔才参与校验；已完成笔和首笔不再进入循环。
- 当前笔的预计到点进入 `advanceNoticeMs`（默认 T−2 分钟）后，剂量或时间任一改动都返回 `LinkLocked(N)`；后续笔仍可改到自己的 T−2 之前。
- `ScheduledEditLock.kt::isScheduledEditLocked` 用“原时刻或改后时刻任一落入锁定期”判定，堵住把已锁定笔改到更晚来解锁；前一笔改动把后续笔整体推远，也按后续笔被改处理。
- `ScheduledPlan.validateLocked(anchorAtMillis, now, fromLinkIndex)` 从当前笔之前的真实开始锚点顺推；相对笔 `anchor + delay`，绝对时刻笔仍按钟点；相邻间隔必须 ≥ `minLinkIntervalMs`（默认 5 分钟）。
- 首笔实际开始晚导致后一笔落入 5 分钟内时整链中止 `INTERVAL_TOO_SHORT`，不发出后续笔。

**剂量规则复用**
- 定时链、大剂量、向导/预设统一走 `BolusDoseRules.check(..., BolusDoseSegment.TOTAL, limits)`；上下限和泵 Max Bolus 仍由 `BolusLimits` / `PumpSafetyLimits` 提供。
- `PlanIssue` 的 `step` 统一为界面 1 基笔号（1=首笔，2=第二笔…）。

**验证**
- 定向测试 44 条全过：`ScheduledPlanTest 14`、`ScheduledBolusChainTest 14`、`ScheduledEditLockTest 5`、`PumpMaxBolusLimitTest 4`、`ScheduledBolusConfigTest 3`、`ScheduledBolusRuntimeFirstDoseTest 2`、`ScheduledBolusStoreTest 2`；debug + release 均 0 failures。
- release mobile + wear 编译通过，APK 已复制 `D:\Programming\apk\controlX2-{mobile,wear}-release.apk`。wear APK 直装手机报 `INSTALL_FAILED_MISSING_SHARED_LIBRARY: com.google.android.wearable`（预期，需装手表）。
- 真机 `4c49b224` 已验证：三行输入、`[取消][+][下一步]`；下一步展示三笔定时链、底栏 `[上一步][+][执行]`；上一步返回后表单保留；第二笔间隔改为 2 分钟时停在第 1 步并显示“第 2 笔间隔少于 5 分钟”。
- 真机 2 笔链已验证：确认页只显示两行，第 3 行空槽不进入确认表；执行态第 3 槽置灰提示“不在本链内”；`057f6cd2` 补 3 条两笔链回归（首笔终态不推进、第二笔终态 `DONE`、第三空槽不误判）。
- 真机未执行首笔：在真实泵上点“执行”会立即输注胰岛素，本轮不代替用户做输注验收；执行后第 3 步的锁定/应用/完成需用户按实际剂量走一遍。

## 2026-11-22 定时链宽限与撤销（历史）

**一句话**：定时第二笔在断连恢复后实际输注成功，但旧链路在 `due + 120s` 就判死。当时改为从“本机交出 `-98`”起算 5 分钟宽限；宽限内无 bolusId 时按 30s 重试 preflight，宽限结束仍无开始证据才发 `CancelBolusRequest(bolusId)` 撤销本笔并报 `GRACE_EXPIRED`。**现行口径已改为 3 分钟（`2308a99d`，`scheduledReconnectGraceMs=180000`），本节 5 分钟为历史。**

**实现要点**
- `ScheduledBolusChain.LinkRun.sentAtMillis`：本机交出 `-98` 的锚点，随链 JSON 持久化；`registerPermission` 同时登记 bolusId 与 sentAt。
- `ScheduledBolusRuntime.tick()`：`SENDING` 的截止时刻 = `sentAtMillis ?: dueAtMillis` + `reconnectGraceMs`，且发送协程在飞时不判死。
- `ScheduledBolusRuntime.dispatchDue()`：只有“尚未交出 `-98`”的 `scheduled_preflight_link` / 权限失败可重试；已登记 bolusId 或已交出 `-98` 后绝不重发。
- `PumppanApplication` 注册独立的取消动作；`ScheduledBolusSender.cancelBolus()` 走与大剂量页相同的 `SendType.BUST_CACHE + CancelBolusRequest`。
- 配置：`scheduledReconnectGraceMs` 当时为 300000（`5c2a708e`），`2308a99d` 已改为 **180000（3 分钟）**；JSON 与 `PumppanPrefs` 均可覆盖；旧 `scheduledLinkLossAbortMs` 保留但不再作为 `SENDING` 的判死阈值。
- UI：向导、定时标签页顶部加 `LastBolusReminder`；定时底栏当时改为全宽“下一步”，2026-11-25 已由三阶段 `[取消][+][下一步]` 取代。
- 回归：定向 `ScheduledBolusChainTest`/`ScheduledBolusStoreTest` 与全量 `:mobile:testReleaseUnitTest` 通过；release mobile+wear 构建通过。真机 `4c49b224` 已验证：向导/定时顶部显示“最后一次 6.00 U 大剂量于 12:11”，定时“下一步”全宽。

### 待办（已拍板，尚未动工）：大剂量执行收口

**结论**：可以纳入“查询器收拢”，但只收“确认与发后取证”，不收“构造剂量 / 发 `-94` / 发 `-98` / 发 `-96`”。`QueryCoordinator` 必须保持只读调度器；写路径另建执行层。命名按“大剂量执行收口”，不叫“查询器管大剂量”。

**目标**
- 手动大剂量与定时大剂量共用一套 `prepare → permission → send → confirm → cancel`，消除 `ScheduledBolusRuntime`/`ScheduledBolusSender` 与 `BolusEntryCoordinator` 的重复语义。
- 定时链变成执行层的一个 job；`QueryCoordinator` 只负责 `BOLUS_OUTCOME` 窗口与 `44/46/182/164` 证据，不登记任何控制/签名/取消请求。

**边界**
- 查询层：窗口何时开、按 1s/其他节拍问什么、证据何时停；窗口长度来自 `reconnectGraceMs` 等可配置项。
- 执行层：剂量校验与构造、`-94` 权限、`-98` 交出、30s preflight 重试、宽限判死、`CancelBolusRequest`、终态落盘。
- 硬约束：已交出 `-98` 绝不重发；只有“尚未交出 `-98`”的链路或权限失败可重试。

**近期最小一步**
- 定时链在 `SendResult.Sent` 后主动打开 `BOLUS_OUTCOME` 窗口，长度 = 本笔 `reconnectGraceMs`；链只消费 `BolusLedger` 的开始/终态证据。这样确认不再依赖页面 tick 或 Activity 存活，宽限与撤销由同一套窗口驱动。

**顺序**
1. 先完成当前定时链宽限的真机端到端复现（断连恢复后第二笔继续 / 宽限结束撤销）。现行宽限为 `scheduledReconnectGraceMs=180000`（3 分钟），5 分钟仅为 11-22 历史值。
2. 再单独做“大剂量执行收口”，先迁定时链；手动大剂量路径不同批改动。
3. 最后才评估把手动路径并入同一执行层，避免同时动两条生产链。

**验收**
- 手动/定时取消走同一 `SendType.BUST_CACHE + CancelBolusRequest(bolusId)` 语义。
- 无 UI/无 Activity 时定时链仍能在窗口内拿到开始证据；宽限结束无证据必撤销并报 `GRACE_EXPIRED`。
- `QueryDomainRequests` 中仍只有只读请求；全量 `:mobile:testReleaseUnitTest` 通过，release mobile+wear 构建通过。

## 2026-11-21 Phase 0（先读）

**一句话**：外部“挑刺”方案已审读并按判断开工。G7 与 `model!!` 已修、测试、提交并推 Gitee；型号覆盖一键清除已编译、真机验证、提交 `4bb1b4f2`。G2/G3 的大改仍后移，安全闸门仍最后。

**已完成并提交 `9a849ad1`**
- G7：`PumppanBolusNotifier.toContent()` 在延展腿在跑时传 `hasExtendedLeg = true`，双波延展通知不再落回普通文案。`PumppanBolusSnapshotTest` 9/9、全量 `:mobile:testReleaseUnitTest` 479/479。
- `model!!`：`PumpCommHandler.onPumpModel()` 空型号直接 warning + return，不推 wear、不写 pref；避免 BLE 回调线程崩溃和误写 `Tandem Pump`。
- release `mobile+wear` 构建通过，APK 已复制 `D:\Programming\apk`（`mobile-release_pumppan.apk` 23,666,786 B / `wear-release_pumppan.apk` 23,692,127 B）。

**已提交 `4bb1b4f2`（Phase 0 剩余）**
- `PumppanSettingsRows.kt`：泵型号非 `AUTO` 时显示“清除型号覆盖 / 当前覆盖：%s（诊断用，重启后仍生效）”，点击写回 `AUTO`。
- 中英字符串 `pumppan_pump_model_override_active`、`pumppan_pump_model_clear`。
- release `mobile+wear` 构建通过；当前 `mobile-release_pumppan.apk` 23,667,798 B。真机 `4c49b224` 选 `t:slim X2` 后出现清除行，点击后回到“自动（按实际）”、清除行消失。

**文档已落**
- `docs/优化方案-结构收口与安全闸门-pumppan.md`：§11 审读结论、§12 勘误。
- `docs/feature/双消息路径归属表-pumppan.md`：9 条同名 path 的实际方向（6 条 Activity→Service、2 条 Service→Activity、1 条 `SET_PAIRING_CODE` 空接收）。
- `docs/feature/绕过面清单-pumppan.md`：Debug 直发标 `intentional`；`/api/pump/messages`、`/api/comm/messages` 标 `待接`；`debug-write-bt-characteristic` 为空实现，不是“刻意放开”。

**排序结论（与用户既定路线一致）**
1. 先做完 CGM 测试抓包；期间只做小时级修复，不动 G2/G3 横切面。
2. 大剂量收口：V2 双轨退出、三份状态合一、legacy `BolusWindow`/`BolusNotifications` 删除。
3. 查询收口：G4 命令清单下沉、12 份首刷、G5 死配置先删不接 budget。
4. 安全收口：口令闸、HTTP 两个 `待接` 端点补门、`debug-write` 删/补。
5. 最后细化补漏。

**下一步**
1. 型号覆盖清除已提交并推 Gitee（`4bb1b4f2`），无需再动。
2. 继续 CGM 抓包；不抽 Router、不迁 `PumpStateWriter`。
3. 大剂量阶段再处理 G6；查询阶段再处理 G4/G5。

## 2026-11-21 双波按腿收尾（先读）

**一句话**：7011 证明 X2 的 `-91/-92` 是**按腿返回“最近完成的那条腿”**，不是整笔判决；旧逻辑只按 `bolusId` 匹配就 `finish`，把仍在跑的 4h 延展杀掉，表现为“查询后亮一下、切页/周期查询又灭”。

**证据**
- `7011` 双波：立即 0.5 U + 4 h 延展 1.5 U。
- 本地 `01:00:45.186` 立即腿 `-91`：`bolusId=7011 / statusId=3 / delivered=500 / requested=500 / ext=0 / type=1 / timestamp=596077247`。
- 同一 id 的 `47` 从 `01:00:45.217` 持续到 `05:00:44`，共 386 帧，`duration=14400 / requestedVolume=1500 / status=1`；`05:01:31` 归零。
- 延展腿 `-91` 直到 `08:46` 的查询才拿到：`delivered=1500 / requested=1500 / ext=14400 / type=4 / timestamp=596091647`（本机 `05:00:47`）。
- `47/-73` 只提供存在性：`bolusStatus` / `bolusId` / `timestamp`（腿开始，运行中恒定）/ `requestedVolume`（只含延展段）/ `duration`（秒）；**没有 delivered / remaining**。历史 `BolusDeliveryHistoryLog.deliveredTotal` 约每 5 分钟一条，可用于校正；历史 `extendedDurationRequested` 是分钟，不能与 47 秒互套。

**已落代码（2026-11-21 快照；相关改动已于 `8ea0cf0c` 起提交，勿按未提交处理）**
- 新增 `bolus/state/BolusLegRules.kt`：`BolusProgramKind` / `BolusRunningLeg` / `LastBolusEvidence` / `LastBolusMeaning`；纯函数 `programKind` / `classifyLastBolus` / `isExtendedRunning` / `legPhase` / `mayHaveExtendedLeg` / `needsCurrentPoll`。细条、V2、流水、通知、调度统一调用。
- `BolusSessionController`：立即腿 COMPLETE 只写 `immediateLegDoneAtMillis`，保持 ACTIVE；延展腿 COMPLETE 才 `finish`，`terminalAtMillis` 取泵 `timestamp`；`45` 空包不盖整笔结束；47 活跃时清 `endObservedAtMillis`；47 活跃转零置 `terminalProbeBolusId`，由协调器补一次 `LastBolusStatusV2Request`。
- `BolusPollScheduler`：延展离页仍 60 s 保活；立即段结束但形态未知时按 10 s 问 46，不等 5 分钟。
- `BolusSessionPersistence`：schema 升 v2，保存 `hasExtendedLeg` / `extendedLegDoneAt` / `endObservedAt` 与第二槽；`endObservedAtMillis` 进签名，避免重启还原旧“已结束观察”。
- 流水 `LedgerEntry` / `BolusEpisodeTracker` / `PumppanBolusLedgerCard`：双腿 requested/delivered 合计；立即腿保持 DELIVERING，延展腿才 FINISHED；行时间进行中显示开始，结束后显示起止。
- 通知 `PumppanBolusNotifier`：`-91/-92` 按腿分别记 delivered，终态优先合计，避免只显示 0.5 U 或 1.5 U。

**常驻通知按钮**
- 真机 `dumpsys notification --noredact`：旧通道 `controlx2.service.v3`、`mDeleted=false`、`actions=1`、动作 `"大剂量"` 仍在。**不是注册到昨晚删的旧通道**。
- 旧通道 `importance=LOW`，MIUI 把“低重要性/静默”通知收起后不渲染 action。通道 importance 创建后不可改，因此迁到 `controlx2.service.v4`：`IMPORTANCE_DEFAULT` + 无声音/无震动，启动时删 v3；`setShowActionsInCompactView` 只属于 `MediaStyle`，不是 `NotificationCompat.Builder` API，已弃用。
- **v4 真机结果**：`importance=3`、`actions=1`，但 MIUI 收起态仍只显示标题/正文，不渲染 action；说明不是单一 importance 问题。
- **BigTextStyle 尝试**：`android.template=BigTextStyle`、`bigContentView=null`，仍无展开箭头和按钮，失败。
- **RemoteViews 自定义布局尝试**：MIUI 直接把通知归入二级“更多通知”页（`custom_aggregate_notification`），自定义按钮不渲染，比原方案更差；已回退到标准 v4 通知，并删除新增的布局/背景资源。
- **最终结论（2026-11-21）**：采用安卓原生通知模式，不再为 MIUI 做收起态兼容。真机标准 v4 通知 `importance=3`、`actions=1`，通知栏展开后“大剂量 / 取消大剂量”原生 action 正常可见；收起态不显示按钮可接受，由 MIUI 去适配原生通知。

**流水文案**
- 去掉“历史”分组标题：流水只有“进行中”需要分组，已结束的笔直接续在后面。

**验证状态**
- 7011 相关状态/流水测试 161 条已通过；统一 release `:mobile:assembleRelease :wear:assembleRelease` 已成功；mobile APK 已装机 `4c49b224`，通知回退后确认为独立常驻卡。
- 仍待办：真机用 25% + 30 min 双波验收按腿收尾（终态：延展腿 COMPLETE 才 finish、整笔时刻取泵 timestamp）。12-01 已验延展进行中文案归属（通知「延后段正在输注」、细条「延展正在输注」，未落回普通立即段）；进行中常驻按钮与终态收尾仍待。通知结论已拍板，不再追收起态按钮。

## 2026-11-13 ~ 11-20 本轮结论（先读）

> 本节是 11-12 之后的最新交接；下面「重启前状态」「一句话现状」保留为历史快照，冲突时以本节和 `docs/决策台账.md` 为准。

**一句话**：四条线都从“设计/试验”推进到“可日常用”，截至 2026-11-20 的 18 个提交全部已在 `i18n-origin/pumppan`（当时最新 `88818d55`）；剩下的是真机验收、通知到点行为和文档收尾，不是主干返工。2026-11-25 又追加 `cc6a5ec6`、`057f6cd2` 两个代码提交与本次文档提交，已全部推送 Gitee。

**蓝牙**
- `bf777a85` 落地配对重试与重连看门狗：`BleLinkPolicy.pairingRetry`、`reconnect.watchdogStartMs`；`PumpCommHandler.onInvalidPairingCode` 与看门狗重挂已接。
- 未验收：>2 分钟真实断链、冷启动即断链、泵端连续拒绝配对三条路径，仍只有代码没有真机证据。

**查询**
- `050ebe20` 落地 46 低频探测：页面 15s、后台 5min，间隔来自 `pump-capabilities.json` 的 `idleBolusProbeVisibleIntervalMs=15000` / `idleBolusProbeIntervalMs=300000`。
- 设置三域退避已跑：60s 起步、连续 2 次不变退到 900s；但 `SettingsQueryBackoff` 的 60s/900s/2 次仍是常量，未进 `query-policy`。
- 未做：CGM 域 15 分钟兜底的配置落地（现 300s）；S5 EDGE、S6 退场复核继续冻结。

**通知**
- `868398a8`（11-19）落 P0/P1/P3/P4/P5；服务通道从 v2 升到 `controlx2.service.v3`（LOW，v2 的 MIN 会被 MIUI 折叠到按钮都点不出来）。
- 临床分级：`controlx2.clinical.v1`（HIGH，严重）/ `controlx2.clinical.warning.v1`（LOW，提示），ID 3100；显示名已改为“输注报警（严重）/（提示）”，22:57 装机后 `dumpsys` 已核对。
- 定时链改为单条 `controlx2.scheduled.progress.v1` / ID 4102 / LOW，整条链原地改文案；旧 `scheduled_bolus` 与 4300+ 到点通知不再创建，4300 只用于清理残留。
- 启动删除三条旧通道：`controlx2.service.v2`、`ControlX2 Background Notification`、`scheduled_bolus`；`Confirm Bolus` 仍被旧确认链使用，保留。22:57 装机启动后真机 `dumpsys` 三条均 `mDeleted=true`，`Confirm Bolus` / `pumppan_bolus_v2` 仍在。
- 通知 policy 删死配置：删除 `service.foreground`、`scheduled.due`、`clinicalRepeatMs` / `maxClinicalRepeats` / `dueGraceMs` / `dueCriticalMs`；真在驱动行为的是 `bolus.progress/failure/unknown` + `service.bolusStatusTtlMs`，其余 entry 只是登记占位。常驻与定时链继续手写，不再做单一 renderer 收口。`:shared:testDebugUnitTest`、`:mobile:compileReleaseKotlin` 通过（`82f5ce13`）。
- 未做：4102 到点仍不发声（当前最小实现只切换文案 + 取消；到点发声后续在同一条独立通知上补）；链终态直接 `cancel()`，没有“完成于 HH:mm”。

**大剂量 / 定时链**
- `60438647` 三笔链真机修复；自动输注默认开启，单条链通知，46 探测与 47 流水已落。
- 时间口径已定：**首笔立即发是设计原则**；第二笔实测 `17:57:54` → `18:18:17`（`20m23s`），与 20 分钟相差几十秒属正常；**通知页显示的是收到“输注结束报文”的时间**，不是开始时间。以上都不是缺陷。
- 终态 `ScheduledBolusNotifications.cancel()` 直接撤通知；`bolus.progress.terminalTtlMs=10000` 由 policy 驱动，不是硬编码。

**文档**
- 本文件补 11-19/20 结论；`docs/README.md` 改为双账本；通知文件清单、通知 P0、查询推进计划 §0 已按当前代码校准；决策台账 51 条。

**11-20 历史快照（当时工作树未提交；后续改动已提交；当前以 Phase 0 为准；不要 `git switch -f`）**
- `docs/HANDOFF-pumppan.md`、`docs/README.md`、`docs/决策台账.md`、`docs/feature/协议差异清单-出处表.md`（文档）
- 源码：`BolusLegRules.kt`、`BolusDelivery.kt`、`BolusSessionHolder.kt`、`BolusSessionController.kt`、`BolusPollScheduler.kt`、`BolusSessionPersistence.kt`、`BolusStatusStrip.kt`、`BolusV2Section.kt`、`BolusFlowScreen.kt`、`BolusEntryCoordinator.kt`、`LedgerEntry.kt`、`BolusEpisodeTracker.kt`、`PumppanBolusLedgerCard.kt`、`PumppanBolusNotifier.kt`、`Notifications.kt`、`CommService.kt`
- 测试：`BolusSessionControllerTest.kt`、`BolusEpisodeTrackerTest.kt`、`BolusPollSchedulerTest.kt`

**下一步（用户可感知）**
1. 定时链到点切 HIGH/alarm 渠道，验 MIUI 是否重新提醒；失败则 cancel 后重发。
2. 终态保留 10s，文案“已完成 N/N · HH:mm”，再撤。


## 重启前状态（2026-11-03；**历史快照**，当前待办以顶部「2026-11-26 待办总表」为准）

### 三树 HEAD（历史快照；`bf777a85`~`72e7242c` 均已推，当前 HEAD `72e7242c`）

| 树 | 分支 | HEAD | 主题 |
|---|---|---|---|
| pumppan | `pumppan` | 代码 `72e7242c`；文档同步 `99f9dd22`；工作树干净 | 2026-11-13~26：蓝牙配对重试/看门狗、46 低频探测、通知通道 v3 + 临床分级 + 旧通道清理、定时大剂量单条链通知、三笔链真机修复、policy 死配置清理，11-22 宽限/撤销、11-25 定时链三阶段与滚动锁定、11-26 CGM 校准独立页与真机 UI 修复、欠账两批收口；定时大剂量 2 笔真机无逻辑错误，进入文案/细化阶段收尾。已推 `i18n-origin/pumppan`。历史批次见 `docs/决策台账.md` |
| i18n main | `main` | `f0543e1` | 归档已完成文档、未完成文档移交 pumppan（2026-11-05 复核，工作区干净） |
| lab | `assets` | `e5c62321` | WORKLOG §95（2026-11-06）；2026-11-09 补记 §96–§103（未提交） |

### 已拍板（不再重复讨论）

- **X2 只读 + 校准例外**：真机实测控制页全部只读、**仅大剂量可执行**；`canControlPump` 保持 `model == MOBI`，**非缺陷、勿擅自放开**。2026-11-26 只新增 `cgmCalibrationControlSupported()` 对 X2 放开 CGM 校准这一条路径；测试失败就删该分支、写死不支持，不做运行时开关。
- **多语 key 白名单**：`values-zh-rCN` 为唯一正式目录；mobile 1090/1084（差 6）、wear 348/347（差 1）属刻意例外，**差额扩大即报警**。
- **pumpx2 版本**：**已升到 `1.9.3`**（2026-11-08 `491d5d1d`，因 `BolusType` 语义重构需要）。原先「维持 1.9.0 暂不升级」的表述作废；后续升级门槛仍为「主线发布 ≥ 下一版且含能力相关变更」。
- **充电图标**：改为挖空矢量并本地采用（`ce4db28`），原「禁带」已解除。
- **`SettingsGroup`**：已删除（零调用 + 实现被否决的折叠方案）；`StatusRow` 保留并标注 0 调用。
- **声音页「更改位图」输入框**：已删除（属我们误引入），并补型号门控（非 Mobi 禁用「应用」+ 原因文案）。
- **星期选择器**：`ControlIQSettingsActions :: SleepDaysSelector` 已落地（不依赖 `MultiDay`）。
- **历史缓存清空**：已修复（清空后不再显示旧数据）。
- **首页显示三项开关**（CGM 图表 / 传感器信息 / 历史同步条）：**用户本人要求新增的本地定制**，不是上游功能（设置页 UI 由 `438aa3f` 引入、`637012e` 图标化；枚举与 state 经 zh 表带入，调试页 `FeatureFlags.kt` 原本靠 `FeatureFlag.values()` 自动列出）。`8309cee` 用 `settingsOnlyFlags` 在调试页遍历里排除这三项，UI 只留设置页；枚举、`xxxState`、`initState`、`Dashboard` 消费点**一律未动**。**回退点：`FeatureFlags.kt :: settingsOnlyFlags`** —— 上游若反对/要求收敛，去掉或清空该集合即可让功能开关页重新出现三行，再移除或降级设置页那三项；回退只是 UI 位置切换，不涉及数据与逻辑。若日后纳入上游，应把设置页 UI 迁到 `FeatureFlags` 页并统一 key。
- **历史库策略 = 全量自动拉取（C 方案）定稿（规格决策，2026-11-04）**：不采用内存环形缓冲（A：重启即空、无回填、后台断档）与有界裁剪（B：按 3h/6h 裁会让 TIR 与 24h 图表失真）。**TIR 硬约束**：`TherapyMetricsCard.kt :: TherapyMetricsCardFromDataStore` 取 `latestItemsForTypes(CgmReadingHistoryLogs, 288)` ≈ 24h（当前实现是 **24h、非多天**，仓库内无 TBR/TAR/GMI 多天统计）；**任何未来裁剪历史库的提议，必须先保证窗口 ≥ 24h + 余量（≥288 条 CGM）**，若将来引入多天统计，则按多天窗口重算。容量事实：`InitialHistoryLogCount=5000` 只是首次追赶的 seqId 跨度（不是上限）；内存只有 `recentSeqIds = LruCache(256)`（按 seqId 去重）与 `itemLruCache = LruCache(500)`（解析缓存）；Room 表 `pumpdata_historylog` 以 `["seqId","pumpSid"]` 为主键、`insert` 用 `IGNORE` 去重，**除调试 `deleteAll()` 外无任何清理，长期无界增长**（下限约 288 行/天）。
- **术语表：历史记录 / 消息缓存 / 本地数据库 / 调试日志文件（2026-11-04）**：**历史记录** = 泵侧下载的历史流水（Room `pumpdata_historylog`，图表与 TIR 的数据源）；**消息缓存** = 调试窗口临时保存的已收消息（`DataStore.historyLogCache`，「查看消息缓存」那块）；**本地数据库** = Room/SQLite 持久层本体（清空数据库相关操作）；**调试日志文件** = Timber 文件日志。禁止再用「历史日志 / 日志缓存 / 运行日志 / 调试记录」互借。落地方式：**只改取值、不改 key**，en/zh 两侧与两处 TM CSV 同步（lab WORKLOG §75）。上游 TIR 未完成（仅 24h/288 点/70–180 占比）只记 `docs/upstream-pr-candidates.md` §8，不进界面文案。
- **本机 git 本地改动屏蔽（2026-12-02）**：`.idea/gradle.xml`、`gradle.properties` 在本机索引打了 `skip-worktree`，屏蔽 Android Studio 每次打开改写的本地 JDK/Gradle 选择与 tooling 并行属性；`.idea/deviceManager.xml`、`docs/我的/` 已入 gitignore。**若需改这两个被标记文件并入库**，先 `git update-index --no-skip-worktree <file>`，改完再重新 `--skip-worktree`；不要直接提交本地 IDE 改动。该标记是本机索引状态、不入库。

### 未完成的下一步

#### 当前第一件事（2026-11-10）

1. **切片 1（通知页流水账）**：`LedgerEntry` + `LedgerStore` + 只计数空实现。三条硬前提：不新增一条泵查询、不参与既有职责（角标/滑动消除/耗材拦截）、不是医疗记录。**设计已定稿（2026-11-12 改判 + 设置页开关）**：`docs/feature/查询 通知 通知页/通知页-流水账-设计.md` §1 = **同页两卡片**（报警卡置顶原样不动 + 流水卡在下，不做整页切换/Tab）；设置页开关「通知页显示大剂量流水」默认关闭（`pumppan-ledger-card`=false），开启后通知页才变两卡片；流水纯内存不落库（§10、§15）。
2. **状态闩锁修复已编译进包**（2026-11-10）：`BolusReconciler.finish()` else → `UNCONFIRMED`；`BolusSessionController.onCurrentBolusEmpty` 对 `UNKNOWN` 收空证据 → 自愈 `IDLE`。release 已出包并 `adb install -r`（`buildVersion=ce437f54`）。
3. **查询层切片 0 已收口**：`PumpTopic` 映射补全，`UNKNOWN` 65% → **0%**；NOTIFICATIONS 从不可达变为最大单一消费者。
4. **通知链路全链路实测通过**（2026-11-09）：大剂量超时触发 → 泵推 `[ALERT, HOME_SCREEN_CHANGE]` → `AlertStatusResponse[INCOMPLETE_BOLUS_ALERT]` → 通知页 `Notifications fetched` → 泵上取消 → 通知页消失。
5. **推送已完成**：15 条历史 + `ce437f54` + `39e3c2c5` 已推 `i18n-origin/pumppan`。
6. 五步真机测试（`0/0/0` 干跑 → `0.05U` 立即 → 方波 0:100 → `-96` 取消 → 双波 50:50，合计 ≤0.5U）**已在 2026-11-08 第四轮完成**（`950ef9eb`）：v2 发送路径连打两笔 0.05U、第二笔取消，确认非旧弹窗兜底。剩余疑点见 #59–#64。

#### 其余待办

1. **大剂量 v2 剩余代码**：① 通知改造（补 `setContentIntent`、正文开始/结束时间、`maxRequests=60` 跟随延后段时长；约 3 文件 40–50 行）；② #61 剂量校验三态（空/非法/合法，挂在字段值上，已定案待实现）；③ #64 横幅重构为泵输注状态视图（两层模型、可见性规则、待验两项）。**已完成**：第 2 页三按钮 + 自动命名预设、入口状态机 `phaseToPage`、三段式页、`BolusStatusStrip` 底栏细条。
   **2026-11-10 新增**：第二步校验统一（`isImmediateLegLive` / `BolusForm.validate(delivery)` / `ACTIVE` 分流 /「扩展」开关禁用 / 顶部常驻提示）；P0 延展判定改用结束证据（`expectedEnd` 只作展示）+ `46` 补证按大剂量页可见性门控；细条改两级取消并补「被覆盖的延展段」提示（`priorExtended`）。**仍未做**：细条「预计结束/剩余量」（用户暂缓，蓝牙断连吞数据）。**多笔两行分别取消已于 2026-11-12 结项、不实施**（泵侧 `-91` 顶掉前一笔，持久化不扩），评估记录归档在 `docs/old/细条-多笔并存-评估与待办.md`。
2. **大剂量批次 A 状态**：S0–S6 全部完成，`-98` 生产通道**已于 2026-11-06 真机送达**（泵回 `-97` 拒绝，非发送层丢弃，见 WORKLOG §95）；2026-11-08 第四轮真机确认 v2 发送路径可连打两笔 0.05U 并可取消。批次 B（向导）已落地 IOB 口径与结果页交接；批次 C（定时大剂量提醒）仅登记、不设计（§5.1）。
3. **TIR 三档（已关闭）**：`docs/feature/TIR多日汇总-远期目标.md` 仅作历史；2026-11-26 已放弃该方向，`#42/#54` 关闭。当前只保留 `TherapyMetricsCard` 的 24h TIR。
4. **蓝牙断连**：看门狗 / 变主动 / 指数退避 / UI 快捷开关四条方向见 `docs/old/bug-蓝牙断连.md`（`57bc4c5`；2026-11-12 阶段完成 · 待细化并归档），是否动 `pumpcomm` 待拍板；真机已确认今日断联为手机端 BLE、泵侧零异常（2026-11-05），可优先按此定向。
5. **术语遗留**：`app_no_debug_logs_are_available_to_share` / `app_debug_logs_found` 仍用「调试记录」；建议未来重命名 3 个 key（`debug_view_history_log_mess`、`debug_no_history_log_entries_present_in_cache`、`debug_database_and_cache_cleared`）。原「两个同名入口」已解决：缓存查看器改叫「缓存查看器 / Cache Viewer」（用户定调：调试页不必严格套术语表，取短），拉取入口仍为「查看历史记录」。
6. **真机待验三项**：清空缓存后重拉、充电图标暗色可读性、~~声音页 X2 只读表现~~（2026-11-04 已验证：X2 不能远程改声音，Mobi-only 门控正确，见 WORKLOG §79）。
7. **能力表 / 巡检**：`shared` 侧 `CapabilityRegistry` 只读骨架（原方案文档已归档：`docs/old/泵能力收敛与自建挡板方案_main.md`，结论过时、仅作追溯）；是否每周巡检 pumpx2 主线 + tag。现状（2026-11-26）：`canControlPump` 仍是 `model == MOBI` 单规则（X2 仅多一条 CGM 校准例外），mobile 内 16 处调用点各自判断。
8. **大剂量执行收口（2026-11-22 已拍板，未动工）**：手动/定时共用 `prepare → permission → send → confirm → cancel`，定时链改为执行层 job；`QueryCoordinator` 仍只负责 `BOLUS_OUTCOME` 窗口与只读证据，禁止收 `-94/-98/-96`。近期先在定时链 `Sent` 后打开窗口并消费 `BolusLedger`；详见本文顶部「待办：大剂量执行收口」。前置：先完成当前宽限逻辑的真机端到端复现。

> 以上细节与「已改 / 没改 / 要改」三态清单统一见 `docs/old/工作清单-2026-11-02至04.md`（内容已并入 lab `i18n/WORKLOG.md` §78），HANDOFF 不再重复维护。

### 已知基线失败

- **无（2026-11-12）**：`VicoCgmChartTest` 的 DST 失败已修复——`UnitsRenderer.pumpTimeToLocalTz` 改为按事件时刻取偏移（`getOffset(time.toEpochMilli())/1000`），`VicoCgmChartTest` 10 条全绿、`:mobile:testReleaseUnitTest` **383/383**。原记录见 `docs/old/bug-基线单测DST失败.md` §7。

---

## 一句话现状（2026-11-12 快照，**历史**；最新以顶部 11-26 待办总表为准）

pumppan 分支已完成「只读表达改造 + 设置页/Debug 页重排 + 暗色可读性修复 + 声音设置/睡眠计划/充电图标改造 + 术语收敛」，`:mobile:compileDebugKotlin` 通过。2026-11-04 这批：术语收敛（历史记录 / 消息缓存 / 本地数据库，38 key 只改取值、key 未改、en/zh `1090/1084`，`9c392f0`）· 自动读取历史记录开关恢复并单独成组（`de763ef` `728ecb2`）· 首页三项开关在调试页已去重（`8309cee`，回退点 `FeatureFlags.kt :: settingsOnlyFlags`）· 本地数据库 **C 方案**定稿（`1791a54`）· TIR 多日汇总列为远期目标（`aa07d41`）· 工作清单出档（`ec97202`）。release 包对应提交 `438aa3f`（用 debug keystore 签名，可直接安装）；**2026-11-04 已重新出包**：`D:\Programming\apk\mobile-release_pumppan.apk`，22,641,133 字节，SHA-256 `6C76E8FCB761043F…422CE4`，11-04 01:26 编译（`assembleRelease`，签名证书与旧包一致）。11-04 后续：缓存查看器改名以区分拉取入口（`82710ea`）、工作清单归档进 `docs/old/` 并并入 lab `WORKLOG.md` §78。**2026-11-05**：设置/调试/控制页行组件统一为 `BaseRow`（`ActionRow` / `NavigationRow` / `ToggleRow` 全部改调，`fe8a887`），`:mobile:compileDebugKotlin` 通过、未出包；同日 HTTP 调试 API 真机实测（设备 `buildVersion=82710ea`）——只读命令全过，`46/-74` 有响应**证实 V2 可用**，`-94` 权限与 `-96` 取消通过，`-98` 大剂量被 `PumpCommHandler.isBolusCommand` 在 BULK 通道拦截（Timeout → HTTP 500，**未送达未输注**），`debug-write-bt-characteristic` 为 stub 不可用；取消后 `CurrentBolusStatus` / `ExtendedBolusStatusV2` 均 Idle、无残留，泵侧今日零异常（详见 `docs/old/HTTP取证与真机点检.md` §8 与 lab WORKLOG §80–§82）；用户另将 `docs/pumppan-审查修改意见.md` 归档到 `docs/old/`（`ec92377`）。**2026-11-09 ~ 11-10**：查询层切片 0 补 `PumpTopic` 映射（`shared/.../query/PumpTopic.kt`，`fromRequestSimpleName`/`fromResponseSimpleName` 两轮补全；`UNKNOWN` 65%→**0%`，NOTIFICATIONS 可达）· 大剂量超时取证全链路闭环（`alert_trigger_20261109b.log`：`[ALERT, HOME_SCREEN_CHANGE]` → `AlertStatusResponse[INCOMPLETE_BOLUS_ALERT, cargo[1]=0x08]` → 通知页有反应 → 泵上取消 → 通知页消失）· **状态闩锁自愈修复**（`BolusReconciler.finish()` else → `UNCONFIRMED`；`BolusSessionController.onCurrentBolusEmpty` 对 `UNKNOWN` 收空证据 → 自愈 `IDLE`；根因：重连后对账整体超时 5s 落 Unknown 且不自愈，导致首页误报「正在输注/断联」）· release 出包 + `adb install -r` 直装（`ce437f54`，23,219,323 bytes）。WORKLOG 已补记 §104；`docs/feature/查询 通知 通知页/通知页-流水账-设计.md` §3 已修正（`dispatchExternalMessage` 数据源系**错误**，真实源为 Dashboard 批通知响应 + 泵推送事件）。

---

## 1. 约定（基线）

> **本项目代码树、分支、远端与产物命名以本表为准**；只读上游镜像与汉化工具目录的全量分工仍见 lab `HANDOFF.md` §二。

| 树 | 路径 | 分支 | 定位 |
|----|------|------|------|
| i18n main | `D:\Programming\controlX2-i18n` | main | **i18n main 分支**：紧跟英文 `main`，基本不做改动（发行版）。超出汉化的改动必须先报备获准 |
| i18n dev | `D:\Programming\controlX2-i18n-dev` | dev | **i18n dev 分支**：紧跟上游 `dev` 做汉化版，**基本不提新功能**；上游 bug 只记录、不在这条线提 PR |
| pumppan | `D:\Programming\controlX2-i18n_pumppan` | pumppan | **个人订制版 / 主战场**：查 bug、改 UI、定制功能；不合入上游、**不提/不开上游 PR**；日常只推 `i18n-origin/pumppan`；GitHub fork 仅由用户手动推，agent 不主动推 GitHub、不开 PR |
| lab assets | `D:\Programming\controlX2-i18n-lab` | assets | **汉化工具与产物**：TM、rules、tools、WORKLOG、HANDOFF，不含产品代码 |

其余目录（只读/产物，全量见 lab HANDOFF §二）：`controlX2-main_dev` = 英文上游 main+dev 镜像；`controlX2-main-zh` = 硬替换老版本，已冻结；`pumpx2-main-dev` = 底层库镜像（main+dev）；`apk` = 唯一产物目录（`_dev` / `_pumppan` 后缀）。

**远端**：`i18n-origin` → `https://gitee.com/pumppan/controlX2-i18n.git`
**硬约束**：

- 新增 UI 文案必须走 `strings.xml` + TM，不硬编码；
- `pumpcomm` / `shared` 模块不引入 Compose；
- 回归禁带两项：72dp 固定行高、`Color.Red` 红字（原第三项「充电图标镂空矢量」已于 2026-11-03 解除，改为本地采用，`ce4db28`）；
- 已冻结的决策：子菜单折叠方案否决（`SettingsGroup` 死代码已删除）；「行可点、弹窗按钮灰」为最终交互规则。
- **X2 只读口径（2026-11-03 真机定案）**：X2 控制页**全部只读，仅大剂量可执行**，`canControlPump` 保持 `model == MOBI`——**这不是缺陷，勿擅自放开**；等 pumpx2 库按固件版本号收敛能力后再评。
- **上游 PR / GitHub 维护口径（2026-12-02 定）**：
  - 开放 PR 共 4 个：`controlX2` #167、#168，`pumpX2` #200、#201，均为**试探性提交**；已观察 3 个周期，上游零推进。
  - 决定**独立维护 pumppan 分支**；PR **暂不关闭**（留一线希望），不催 review、不擅自重提/改稿/合并/关闭。
  - GitHub 访问缓慢：等**一个大段落搞定后再手动更新** fork，不逐段同步；日常开发 git 走国内 Gitee `i18n-origin/pumppan`。
  - **硬件缺口**：无 wear 真机、无 Mobi 真机；涉及 GitHub 评审、Mobi 能力、wear 端的部分当前**只能模拟器模拟**，验收口径受限，相关待办一律标注「待真机」。

### 1.1 构建与签名约定

1. **签名沿用现状**：继续使用仓库内公开的 `debug.keystore`（`mobile/build.gradle` 的 `signingConfigs.release` 块，默认口令 `password`、别名 `alias_name`）。三棵树 main / dev / pumppan 的配置与 keystore 完全一致（同一 blob `43135b2f`，上游 `65c6a95` 提交）；**release 证书 SHA-256 前缀 `1289b7a3…`**。debug 走本机 AGP 自动生成的 `~/.android/debug.keystore`（证书 `6d5cd025…`）。
2. **默认构建 release**：日常出包用 `.\gradlew :mobile:assembleRelease`，不再用 debug。
3. **产物命名约定**：三条线用后缀区分，避免覆盖，统一放 `D:\Programming\apk`：

   | 支线 | mobile | wear |
   |------|--------|------|
   | main | `mobile-release.apk`（**不带后缀**） | `wear-release.apk`（不带后缀） |
   | dev | `mobile-release_dev.apk`（`_dev`） | `wear-release_dev.apk`（`_dev`） |
   | pumppan | `mobile-release_pumppan.apk`（`_pumppan`） | `wear-release_pumppan.apk`（`_pumppan`） |

   当前 pumppan 出包固定覆盖上述两个 `_pumppan` 文件名；不要使用 `controlX2-mobile-release.apk` / `controlX2-wear-release.apk` 这类临时命名。`controlX2_mobile-release_约旦大兵汉化.apk` / `controlX2_wear-release_约旦大兵汉化.apk` 属旧 main-zh 遗留产物，**不再产出、不要覆盖**（仅作存档）。
4. **覆盖签名途径**：只能通过 JVM 系统属性 `-DRELEASE_STORE_FILE=… -DRELEASE_STORE_PASSWORD=… -DRELEASE_KEY_ALIAS=… -DRELEASE_KEY_PASSWORD=…`（`build.gradle` 读的是 `System.properties`）；写进 `gradle.properties` 无效。
5. **注意**：debug 与 release 证书不同（`6d5cd025…` vs `1289b7a3…`），同一 `applicationId` 不能互相覆盖安装，切换前先卸载。

**11-20 历史产物状态**（2026-11-20 22:56/22:57）：`88818d55` 的 mobile + wear release 构建成功；`mobile-release_pumppan.apk` 23,665,186 B / SHA-256 `80E8E272…517EE4`，`wear-release_pumppan.apk` 23,692,127 B / SHA-256 `440855E5…E7754E`，均已复制到 `D:\Programming\apk`。mobile 已于 22:57:36 `adb install -r` 到 `4c49b224`，启动后 PID 正常、旧通道删除与临床改名已核对。上一版 `ce437f54`（23,219,323 bytes，11-10）保留作回退参照。

### 1.2 环境与单测

1. **本机资产目录 `D:\winapps`（缺工具链先在这里找，不要重复下载）**：

   | 目录 | 体积 | 用途 |
   |------|------|------|
   | `android-sdk` | ~11.7 GB | Android SDK，`ANDROID_HOME` / `ANDROID_SDK_ROOT`（机器级） |
   | `android-avd` | ~11.0 GB | 模拟器镜像 |
   | `.gradle` | ~4.5 GB | **`GRADLE_USER_HOME`**：依赖缓存、wrapper、init.d |
   | `robolectric` | ~1.5 GB | 11 个 `android-all-instrumented` jar（SDK 26–36），平铺存放 |
   | `jdk-21.0.12.1` | ~318 MB | `JAVA_HOME`（用户级）+ `org.gradle.java.home` |
   | `node-v24.22.1-win-x64` | ~102 MB | Node 运行时 |

2. **Gradle init 脚本只能放 `D:\winapps\.gradle\init.d\robolectric-mirror.gradle`**：`GRADLE_USER_HOME=D:\winapps\.gradle` 是机器级设置，放 `%USERPROFILE%\.gradle\init.d` **不会加载**。脚本做两件事：① 追加阿里云 Maven 镜像（`maven.aliyun.com/repository/public`、`/google`，不替换原有 `google()/mavenCentral()/jitpack`）；② 给所有 `Test` 任务设 `robolectric.offline=true` 与 `robolectric.dependency.dir=D:\winapps\robolectric`。回退方式：删除该文件。

3. **终端 `CI=true` 会踩坑**：`mobile/build.gradle` 中 `CI` 分支的 Robolectric 配置在 `CI=true` 时把 Robolectric 切到离线模式并指向 `~/.robolectric`（只有 API 35 一个 jar），导致 40 例测试报 `Path is not a file`。本地跑测前先 `Remove-Item Env:\CI`。（`CI` 只存在于当前终端会话，不是用户级/机器级变量。）

4. **`local.properties` 被 `.gitignore` 的 `local.properties` 规则忽略**：三棵树各自已有 `sdk.dir=D:/winapps/android-sdk`，但新 worktree **不会自动生成**；因 `ANDROID_HOME` 已在机器级，AGP 可回退环境变量，不阻塞构建。

5. **测试现状**（2026-11-03 快照）：`:shared` 15/15 通过，`:mobile` 98/99 通过；唯一失败是基线 DST 用例 `VicoCgmChartTest.toCgmDataPoint_appliesPumpLocalTimezoneCorrection`。**2026-11-12 已修复**（`pumpTimeToLocalTz` 改取事件时刻偏移），全量 383/383 绿；记录归档在 [bug-基线单测DST失败.md](old/bug-基线单测DST失败.md)。

6. **Robolectric jar 缺失时**：从阿里云 `https://maven.aliyun.com/repository/central/org/robolectric/android-all-instrumented/<ver>/` 取（`<ver>` 形如 `13-robolectric-9030017-i7`），jar **平铺**放入 `D:\winapps\robolectric`（文件名即 `android-all-instrumented-<ver>.jar`），Robolectric 从此目录直接读取，不再写 C 盘 `~/.m2` 或 `~/.robolectric`。

---

## 2. 推进路线

1. 功能先在 **pumppan** 验证（编译 + 真机）；
2. 回主线时按 **main → dev** 顺序规划移植点，不做反向；
3. 迁移清单（本次未纳入 pumppan 的 main-zh 改动全量登记）：
   `D:\Programming\controlX2-i18n\docs\feature\UI迁移清单-controlX2-main-zh-to-i18n.md`
4. 批次划分见该清单 B1–B5；其中 **B5（TIR 数据源适配）已完成**（见 §4 与 `TherapyMetricsCard :: TherapyMetricsCardFromDataStore`），其余批次已在本分支以「按 pumppan 场景重写」的方式落地，**不是原样 cherry-pick**。

---

## 3. 本轮已做（含证据）

### 3.1 型号门控与只读表达

- **型号门控数据层**：`CommService.kt` 中临时基础率按钮的 `determinePumpModel(Prefs(applicationContext).pumpModelName())`（原引用未解析的 `dataStore`）；写入点 `CommService.kt` 连接回调的 `setPumpModelName`。
- **控制页 13 行组件化**：`Actions.kt` 统一行样式；`RowStyle.kt` 新增 `DangerousRowMinHeight = 88.dp`。
- **子菜单「行可点、弹窗按钮灰」**：入口/操作行保持可点，禁用落在弹窗确认按钮，并在弹窗正文顶部渲染原因（复用 `cartridge_insulin_control_unsupported_model` + 型号）。
  落点：`CGMActions.kt`、`QuickBolusSettingsActions.kt`、`ControlIQSettingsActions.kt`、`SafetyLimitsActions.kt`、`ProfileActions.kt`；
  组件参数化：`AddProfileDialog.kt` / `AddSegmentDialog.kt` / `EditSegmentDialog.kt` 增加 `enabled` + `reasonText`。
  例外（规则允许）：`ProfileActions.kt` 的「刷新缓存」「激活配置」两处点击即执行、无弹窗，保留行级灰。
- **同步泵时间 / 查找泵**：已从设置页搬到控制页底部（`Actions.kt` 中 `settings_sync_pump_time` 与「查找泵」两个 `ListItem` + 对应 Dialog），设置页原位置仅保留注释。

### 3.2 设置页

- **重排与分隔线**：`Settings.kt` 两档，组间 `SettingsDivider()`（1.5dp + `colorScheme.outline`，与控制页 `GroupBoundary` 同规格）、组内 `SettingsRowDivider()`（0.5dp + `colorScheme.outlineVariant`，与 `GroupDivider` 同规格），均无额外留白；全页 8 处组间线、12 处组内线。无组标题（「首页显示」标题按用户要求注释保留、不渲染）。
- **顺序**（最终渲染）：语言 → 启用服务 → 强制重载 → 重新配置泵 → 重新配置应用 → 泵主机设备 → 重置 → 大剂量按钮 → 临时基础率按钮 → 首页显示（3 开关）→ 自动读取历史记录（单独成组）→ Nightscout → xDrip → 调试选项。
- **支持包搬家**：菜单与弹窗移到 Debug 页（`Debug.kt` 的 `showSupportBundleDialog` 所在块），资源 key **不改名**，仍用 `settings_*`；设置页整块以注释保留（`Settings.kt` 中标记 `// 已搬去 Debug 页` 的两处注释块）。
- **常驻通知两行开关**：搬至 Nightscout 之前，原位置注释保留（`Settings.kt` 中标记 `// 已移至 Nightscout 前` 的注释块）。
- **首页显示三开关**：`Settings.kt` 的「首页显示」开关区；后端 `FeatureFlag.kt` 的枚举 + `defaultValue` + 全局 `mutableStateOf` + `set()` 同步写 Prefs（`cgmChartVisibleState` / `sensorInfoCardVisibleState` / `historyLogSyncBarVisibleState`）；消费点 `Dashboard.kt` 的 CGM 图表 / 传感器卡 / 历史同步条三处；启动初始化 `PumppanApplication` 的 `FeatureFlag.initState(this)`。

### 3.3 Debug 页

- **六组重排**：G1 禁用服务 / G2 支持包·发送泵消息·查看消息缓存·同步进度·查看历史记录（拉取）·缓存查看器 / G3 清除调试日志文件·清空本地数据库 / G4 弹窗开关·HTTP API / G5 泵状态·泵型号覆盖 / G6 功能开关 / 页尾返回。
- **支持包搬入**：`Debug.kt` 的 `showSupportBundleDialog` 所在块，弹窗正文改用既有 `settings_send_debug_files_with_logs_query`（后统一为 `debug_*` 引用），未新增 key。
- **蓝牙监听整段注释**：`Debug.kt` 中 `FeatureFlags.ConnectionSharing` 判断整段（2026-11-03 复核：`if (FeatureFlags.ConnectionSharing ...)` 整块被注释）。原因：t:connect 共享连接已被上游关闭，`FeatureFlags.ConnectionSharing` 为 `const false`，开关已无实际用途；代码原样保留备查。
- **三个全屏查看器暗色修复**：新增 `DebugPopupSurface`（`Debug.kt` 的 `DebugPopupSurface` 组合函数，`Surface(surface/onSurface)` + `fillMaxSize`），替换 `Color.Black/DarkGray` 半透明遮罩与 `Color.White` 白底；应用于消息缓存 / 历史记录 / 泵状态三个查看器（`DebugPopupSurface` 的三个调用点）。
- **「缓存查看器」空数据护栏**：`Debug.kt` 中该查看器的空数据护栏（缓存为空时 Toast 提示 `debug_history_log_messages_not_loaded`，不打开弹窗），避免空白全屏遮罩 / 响应解析链上的 null 崩溃。
- **顺带修掉搬移引入的三处编译错误**：`Debug.kt` 的 `SupportBundleSummary` import 路径 `presentation.util.SupportBundleSummary`；`Debug.kt` 补 `AlertDialog` / `TextButton` import；`PumppanSettingsRows.kt` 的 key 名 `pumppan_pump_model_refresh_hint`。

### 3.4 资源与 TM

- 新增 key（仅本轮）：`debug_history_log_messages_not_loaded`（`values/strings.xml` 与 `values-zh-rCN/strings.xml` 同名 key）。
- 首页显示 7 个 `settings_home_show_*`（en/zh 双侧各 7 条）。
- TM：`i18n-pumppan/tm/translations_cn.csv` 已登记上述条目；**主 TM 不登记 pumppan 定制 key**（主 TM 只服务 main 汉化线，pumppan 定制功能回主线时再补）。

### 3.5 构建产物

- `.\gradlew :mobile:assembleRelease` → **BUILD SUCCESSFUL in 5m 17s**
- 产物：`mobile/build/outputs/apk/release/mobile-release.apk`，22,621,279 bytes
- 签名：`mobile/build.gradle` 的 `signingConfigs.release` 块默认使用 `../debug.keystore`，`buildTypes.release.minifyEnabled false` → **已签名、可直接安装**
- 已复制为 `D:\Programming\apk\mobile-release_pumppan.apk`（覆盖旧的 22,599,571 bytes / 2026-11-02 03:13 同名文件），MD5 `1EEF1BD86DB0C9450220066E761CF452` 与源一致

### 3.6 `HISTORY` 每 5s「计划一次、被拒一次」收口（2026-11-12 17:2x，已装机复验）

- **现象**：`/api/query/stats` 连续多拍 `domains:["HISTORY"], requests:1, sent:0, rejected:1`，
  `nextDueIn.HISTORY` 为极大负值。
- **根因（两条叠加）**：① `Dashboard.dashboardCommands` 仍带 `HistoryLogStatusRequest`，
  进页 / 连接建立 / 下拉刷新三条页面路径会抢先经**同一个** `PumpCommandPort` 发一遍，
  把协调器那一拍压成 `THROTTLED`；② 协调器只在 `sent > 0` 时推进 `lastPlannedAt`，
  被 `THROTTLED`/`DUPLICATE`/`IN_FLIGHT` 挡住时仍每拍重试，退化成 5s 空转。
- **改法**：`Dashboard.kt` 摘掉该请求（`HISTORY` 域独占）；`QueryCoordinator.tick`
  新增 `coveredDomains`——一轮 `sent=0`、未 `hitBusy`、且全部拒绝理由属
  `THROTTLED`/`DUPLICATE`/`IN_FLIGHT` 的域按「已跑」推进计时（`BUSY`/`QUIET`/`SEND_FAILED` 仍不推进）。
- **验证**：`QueryCoordinatorTest` 全绿；`mobile-release.apk` 23,278,968 B 装机后
  启动 4 分钟内 `HistoryLogStatusRequest` 的 `SENT-MESSAGE` **只有 1 条**（改前 3 条），
  `nextDueIn.HISTORY` 由负值恢复为正并正常倒数（+267s → +152s），首页数据正常刷新、无崩溃。
- 细节与时间线：`docs/feature/查询 通知 通知页/查询器改造-推进计划.md` §7.14。
- **顺带收敛**：`Dashboard.waitForLoaded` 的「等字段填满」补拉由无限循环改为
  `4 × 2.5s ≈ 10s` 上限（超限打 `gave up ... still null N/12` 后交回协调器周期域）；
  同时把触发点从 `refreshing` 改为独立的 `loadTrigger`（否则收尾置 `false` 会让 effect
  自我重触发、变成每 10s 一轮），并只在 `pumpConnected == true` 时启动。
  `Landing` / `Dashboard` 的整批补拉（刷新按钮、下拉、`onStart`、连接建立）保留，
  理由与分界见 `查询器改造-推进计划.md` §7.14 补记。真机 45s 复验：1 次 `loading done`、
  4 次 CACHED 批、首页数据齐、`nextDueIn` 全正、无 FATAL。

---

## 4. 未完成 / 待办

> 2026-11-04 起的统一待办见 `docs/old/工作清单-2026-11-02至04.md` 与 lab `i18n/WORKLOG.md` §78；本节保留 2026-11-03 快照细节。

| 项 | 说明 |
|----|------|
| **定时大剂量（C 轮）** | **2026-11-25 三阶段主体已实现**：输入/确认展示/执行后应用；点执行立即发首笔并锁首笔，未执行且未进 T−2 的后续笔可改；应用统一复检、非法不落盘；首笔后不再循环校验；2 笔链收尾已补回归。链 3 笔 / 预约池 6 条模板（R21）、外来大剂量 `CHAIN_ABORTED`（R22）、免确认超级开关（R23，默认关不持久化）、提前 2 min / 后续笔宽限 3 min、流水纯内存 + 单条链状态（§8.0）、参数全部可配（§3.1）。**未验收**：第③阶段真实输注、应用、完成；已知未决见设计 §17.9。正本 `docs/feature/大剂量V2/定时大剂量-设计.md` §17；C16/C17 已结案，仅余真机校默认值 |
| 真机暗色复核 | `DebugPopupSurface` 只换了主题 token，浅色/暗色两套都要实机看：三查看器的 ✕/导出按钮、筛选框标签、条目计数条 |
| 测试 | `:mobile:compileDebugKotlin` 通过，但**未跑单测 / roborazzi 截图测试** |
| Debug 页遗留缺陷 | 同步泵时间失败走 5 秒静默降级；过滤框把输入直接当过滤值（非崩溃诱因，仅交互瑕疵）〔2026-11-04 复核：HTTP API 启停 / 资格事件 / 清除调试日志均已改用资源并带反馈（`be6a92e`）；同步进度条 50dp 空白已修，`HistoryLogSyncProgressBar.kt` 完成态提前 `return`〕 |
| TIR 适配 | 迁移清单 **B5 已完成**（`TherapyMetricsCard :: TherapyMetricsCardFromDataStore`，最近 288 条 CGM 读数实算） |
| TM 边界 | pumppan 定制 key 只进 `i18n-pumppan` TM，主 TM 保持干净 |
| wip 三件套 | 按设计重做，不继承旧分支实现 |
| 向上游递进 | 充电图标挖空矢量已在本分支实施（`HorizBatteryIcon.kt :: getPainterForBatteryPercent` + 6 × `battery_horiz_*_charging.xml`，`ce4db28`；原「禁带」已解除）；连同 PR #162 细节等需向 GitHub 提的事项，**等用户决定**，不在本分支擅自动手 |

---

## 附 A · 常用命令

```powershell
# 进入工作树
cd D:\Programming\controlX2-i18n_pumppan

# 仅编译（快速校验）
.\gradlew :mobile:compileDebugKotlin --console=plain

# 构建 release 包（输出 mobile\build\outputs\apk\release\mobile-release.apk）
.\gradlew :mobile:assembleRelease --console=plain

# 推送（不带 --force）：日常只推 Gitee；不开/不提上游 PR，GitHub 仅由用户手动推
git push i18n-origin pumppan

# 核对远端与本地
git ls-remote i18n-origin pumppan
git status --short
```

---

## 附 B · 本次改动文件清单

```
mobile/src/main/java/com/jwoglom/controlx2/presentation/screens/sections/Debug.kt         | 389 +++++-----
mobile/src/main/java/com/jwoglom/controlx2/presentation/screens/sections/Settings.kt      |  49 ++-
mobile/src/main/java/com/pumppan/controlx2/PumppanSettingsRows.kt                         |   2 +-
mobile/src/main/res/values-zh-rCN/strings.xml                                            |   1 +
mobile/src/main/res/values/strings.xml                                                   |   1 +
5 files changed, 236 insertions(+), 206 deletions(-)
```

（另有本文件 `docs/HANDOFF-pumppan.md` 为新增。）
