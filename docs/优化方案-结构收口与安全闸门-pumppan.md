# 优化方案：结构收口与安全闸门（pumppan）

> 状态：**方案稿（只读分析 + 不动代码）**，2026-11-21；**执行状态补记 2026-11-26**
> 基线：方案初稿 `6d5aaf09`（2026-11-21）；当前复核基准 `72e7242c`（2026-11-26）
> 关系：`docs/现行架构与能力边界-pumppan.md` 只作参照，不作为证据；本文所有结论回链到代码锚点
> 边界：只回答「现状是什么、缺口在哪、按什么顺序补、怎么判定补完了」，不记进度流水（进度仍归 lab `i18n/WORKLOG.md`）
> **2026-11-21 修订一（用户判断）**：撤回首版的「发送层第二道闸」。Debug 页大量功能本就是**刻意越过安全限制来测试**的，在发送层加闸意味着每次测试都要显式豁免——这种闸门迟早变成装饰，还会训练出「看到拦截就加豁免」的习惯。G1 因此降级为「**绕过面收敛**」：不主张加发送层闸，只主张「哪里能绕过」有唯一答案、覆盖状态别默默粘住（生命周期见修订二）。本节标题里的「安全闸门」按此重定义：不是加一道闸，是让绕过的入口只剩一处且可查。
> **修订二（同日）**：覆盖生命周期**选定 (b)**（持久 + 诊断页一键清除）；确认 Debug 页下已有 `DangerousCommands` 二级页（4 个高风险开关，把最危险的指令集中在此）；下一步是给该页加**口令闸**——按此定案，口令是**入口闸**（一次，不做逐调用校验），要点见 §3 G1-补。「绕过面清单」因此从「从零建」改为「核对覆盖面 + 成文」。
> **修订三（同日，用户定案）**：① 口令闸**最后做**，且**口令明文写在源码里**——理由：开源程序，能找到常量的人本来就能改包，他会直接用口令；找不到的人已被拦住。原「salt + hash」写法作废，`V6`（忘记口令的恢复路径）随之消解。② `debug-write-bt-characteristic` 未过 `unsafeEndpointsBlocked()` 的理由，**复核后不成立**：该函数只有 `// todo` 和空响应，并没有实际写 BLE 的能力，不能记作“刻意放开”。详见 §12.2；安全收口时按“删路由或实现后接门”处理。W1 仍只剩 1.1–1.4。

> **收口执行状态（2026-11-26，基准 `72e7242c`）**：本文是方案稿，执行进度以代码为准。
>
> | 项 | 状态 | 证据 |
> |---|---|---|
> | W1.1 G7 红测 + `toContent` 传 `hasExtendedLeg` | 已完成 | `9a849ad1` |
> | W1.2 型号覆盖“当前覆盖 + 一键清除” | 已完成 | `9a849ad1` 后随 UI 落地 |
> | W1.3 绕过面清单 | 已完成并复核 | 本文档改为 3 开关 + 4 POST；见 `feature/绕过面清单-pumppan.md` |
> | W1.4 `model!!` 安全解构 | 已完成 | `9a849ad1` |
> | W2.1 `PhoneMessageRouter` / `PumpEventRouter` | 未做 | 归属表已冻结，见 `feature/双消息路径归属表-pumppan.md` |
> | W2.2 `PumpStateWriter` | 未做 | 写点仍散在 DataStore/页面 |
> | W2.3 命令清单下沉 | **部分完成**：查询域清单已下沉，12 份首刷未统一 | `728376cf`；`BolusLimits.Default` 约 25 处、`waitForLoaded()` 12 份 |
> | W3.1 配置“删或接” | 已完成：死配置删除、adaptive 外置、3 个死 topic 停登记 | `f7c64800`、`72e7242c` |
> | W3.2 统一 `PolicyJsonReader` | 未做 | 四套 loader 仍在 |
> | W3.3 `BolusLimits.Default` 清零 | 未做 | 约 25 处 |
> | W3.4 V2 双轨退出 | 未做 | 需真机回归后删 legacy |
> | W3.5 通知 renderer 收口 | **部分完成**：`NotificationRegistry` 已在，8 处通道创建未统一 | O6 |
> | W4.1 危险指令页口令闸 | 未做（最后做、明文常量） | — |
> | W4.2 HTTP 安全门 | 已完成：`debug-write` 删除、`pump/messages`/`comm/messages` 补门 | `f7c64800`、`SEC-01` |
> | DIAG-TEMP 下线 | 已完成 | `72e7242c`、`DIAG-01` |
>
> 结论：**W1/W3.1/W4.2 已收口；W2 只完成查询域；W3.2–W3.5、W4.1 仍挂**。本文 §1 的“4 个开关、5 个 POST、`debug-write` 空实现、3 个死 topic”均为 11-21 基线，现状以本表为准。

---

## 0. 这份方案怎么读

三条纪律，和架构正本一致：

1. **锚点用「文件 + 符号名」，不写行号**。行号只在本文明确标注「本次测量」时出现，用于描述函数体量，不当定位用。
2. **状态分三档**：`confirmed`（我读到代码/跑出结果）、`inferred`（由代码结构推出、未运行验证）、`unknown`（本次没有证据，不进结论）。
3. **本方案不重开 O1–O7**。`docs/feature/项目优化登记-pumppan.md` 已经把症状盘完了，本文做的是它上面缺的那一层：**O1–O7 共用的地基，以及 O1–O7 没覆盖到的结构缺口**。

本次实际读过 / 跑过的范围：`mobile`、`shared`、`pumpcomm`、`wear` 的 main 源集；`docs` 索引与三份核心文档；`shared:testDebugUnitTest` 与 `:mobile:testReleaseUnitTest`。没有读 `clientcomm`、`db` 的逐文件实现，没有做真机取证。

---

## 1. 一句话结论

代码本身不烂，烂在**边界**：`com.pumppan` 这一层已经长到 100 个文件 / 19,575 行，但它的三条边界始终没关上——

- **入口边界**：消息路由在 Activity 和 Service 各有一份，9 条 path 同名出现（复核后不是 9 条都双处理，见 §12.1）；
- **状态边界**：100 个 `MutableLiveData` 谁都写，UI 自己写 42 个字段（G3）；
- **配置边界**：四套 JSON loader、8 段策略里 5 段没有消费者（G5）。

外加一条**不是「缺闸」而是「绕过面」**：默认路径的能力判断本来是对的；四个高风险开关其实已经集中在 `DangerousCommands`（Debug → 危险指令）页里，但 Debug 页本身 32 处直发、HTTP 的 5 个写端点仍是另外两个入口，且覆盖状态会跨重启留在 prefs 里（G1）。

所以下一步不是再审查一轮、也不是再加功能，更不是加闸，而是**把边界和绕过面收掉**：先让绕过只剩 Debug 页一处并对齐入口（G1/G2），再关状态（G3），配置面只做「删或接」二选一（G5）。大剂量/查询/通知三域的收尾（O1–O7）在这三件事之后做，返工最少。

---

## 2. 基线（本次核对的数字）

| 维度 | 实测值 | 说明 |
|---|---|---|
| main 源集规模 | **338 个 .kt / 68,374 行**（2026-11-26 复核） | mobile + shared + wear + pumpcomm，不含 test |
| 其中 `com.pumppan` | **100 个 / 19,575 行** | 占文件 30%、行 29%，全部是产品逻辑 |
| >800 行的文件 | **15 个** | Debug 2629、VicoCgmChart 2261、MainActivity 1664、HttpDebugApiService 1400、PumpCommHandler 1317、BolusWizardTab 1106、DiagMonitor 1087、ScheduledBolusTab 1075、CommService 1024、Actions 971、BolusSessionController 911、Settings 896、WearApp 878、wear MainActivity 845、Landing 822 |
| 文档 | **56 个 md/txt / 1.68 MB** | 最大两份是《大剂量功能设计-v2》174 KB 与《查询层收敛-设计》145 KB |
| i18n 缺口 | mobile 1602/1594（差 8），wear 348/347（差 1） | 与 HANDOFF 里写的「1090/1084」已不符，属文档漂移，见 §9 V5 |
| Kotlin 内中文字面量 | **37 行 / 10 个文件** | 26 行集中在 `DiagScreen`，其余在 `FeatureFlag`/`DiagMonitor`/`ScheduledBolus*` |
| 单测基线 | `:shared:testDebugUnitTest` **30/30 绿**；`:mobile:testReleaseUnitTest` **479 跑出 1 红** | 红的是 `PumppanBolusSnapshotTest.dualExtendedRunning…`，见 G7 |
| 出包产物 | mobile 23,666,786 B / wear 23,692,127 B（今日 21:33 / 21:26） | 与 HANDOFF 记录的哈希大小不一致，属重新出包 |

上表每一个数字都可以用一条命令复现（见 §10）。

---

## 3. 七个缺口

每条给：现象 → 证据 → 影响 → 修法 → 判据。**G1 是唯一带安全性质的**，单独在 §4 展开责任闭合。

### G1 「能绕过能力闸门」的面有三处，且覆盖状态跨重启留存（`confirmed`，结构）

> 首版把这条写成「写路径只有一层闸，应加第二道闸」。按用户判断撤回：**Debug 页的越权是刻意的测试手段，不该被闸门挡**。剩下的真实问题是「绕过面散着」和「覆盖粘住」，不是「缺闸」。

**现象**：`CapabilityTable` 看起来是「(型号, 能力) → 允许集」，实际上 `TSLIM_X2_ALLOWED` 是空集、`MOBI_ALLOWED` 是全部 12 项，等价于旧的 `model == MOBI` 判断——**这一层本身没问题，默认路径下它就是对的**。真正要记的是它的输入：`determinePumpModel(pumpDeviceName)` 优先返回进程级 `var pumppanModelOverride`，而后者写在 `PumppanPrefs`、每次进程启动都由 `PumppanPumpModel.apply()` 灌回。调试页把它设成 MOBI 后，真实 X2 上的普通页面（不只是 Debug 页）也会把 Mobi 专有项显示成可点。

**证据**：

| 环节 | 锚点 | 读到的事实 |
|---|---|---|
| 覆盖变量 | `shared/util/PumpDeviceNameUtil.kt::pumppanModelOverride` | `@Volatile var`，`determinePumpModel = override ?: determinePumpModelFromName(...)`；注释自认「只看不点，Mobi 专有操作在真实 X2 上可能出错」 |
| 持久化 | `PumppanPrefs::pumpModel/setPumpModel` + `PumppanPumpModel::apply` | 值落 SharedPreferences，**每次启动自动重灌**，没有「本次会话有效」的语义 |
| 闸门 | `shared/capability/CapabilityTable.kt::allows` | X2 空集 / MOBI 全集；`apiVersion` 不参与判定 |
| 消费 | 17 个 UI 文件调用 `determinePumpModel(...)` + `canControlPump(...)` | 页面按钮可用性、常驻通知的临时率按钮（`CommService::createNotification`）都靠它 |
| 提示 | `Actions` 页 `PumppanModelOverrideBanner()` | 覆盖生效时确实有横幅——这一点已经做对 |
| 发送 | `CommService::TO_PUMP_COMMANDS → sendPumpCommMessages` → `PumpCommHandler::command` | 只做字节转发 + 签名/加密/连接检查，无型号检查 |
| 第二绕过面 | `HttpDebugApiService`（`/api/pump/raw-command`，端口 18282） | 需偏好开启 + Basic 认证；注释明确「skips isBolusCommand filtering」 |

**影响**（按严重度从高到低，且都不涉及「要加闸」）：

1. **覆盖粘性**：调试覆盖写在 prefs、启动即生效。忘了关就一直是「按 Mobi 渲染 X2」，普通页面上的可点项与真实能力不符——横幅能提示，但横幅不会阻止误点。
2. **绕过面没有唯一入口**：能力判断在 UI、越权在 Debug 页、raw 命令在 HTTP API。三处各有一套「谁能过」的隐含规则，导致「发送层要不要加闸」这类讨论反复出现（首版就是被这个问题带偏的）。
3. **`model!!`**：`PumpCommHandler::onPumpModel` 在型号未知时直接崩在 BLE 回调线程。这与越权无关，是纯 bug。

**修法**（都不加闸）：

1. **覆盖生命周期 = (b)（2026-11-21 已拍板）**：保留持久，但补「覆盖中」显式提示 + 诊断页一键清除。落在 `PumppanPumpModel` / `PumppanPrefs`，判据见 W1.2。
2. **绕过面其实已经收得不错，缺的是「核对覆盖面 + 成文」**：`DangerousCommands` 页在 11-21 基线集中了 4 个高风险开关——泵型号覆盖（`PumppanPumpModelRow`）、`unsafe-raw-commands`、断连监控（`DiagMonitor`）、定时大剂量「不确认即输注」（`scheduledAutoSend`）。要补的不是从零建清单，而是核对：Debug 页直发里哪些算越权、HTTP 写端点是否都过同一道门。（2026-11-26 补注：断连监控 `DIAG-TEMP` 已整体下线，本页现为 3 个开关；`debug-write` 已删除，HTTP 现为 4 个 POST 且全部过门。）
   - **已确认的事实**：`unsafeRawCommandsEnabled()` 只在 `HttpDebugApiService::unsafeEndpointsBlocked()` 里被读，而该门只被 **2** 个端点调用——`POST /api/pump/raw-command`、`POST /api/pump/bolus-probe`（默认关、返回 403）。**Debug 页自身的直发不受它约束**，这是刻意的（Debug 页就是测试面），但必须写进清单。
   - **一处此前的定性已推翻**：`POST /api/pump/debug-write-bt-characteristic` 函数体只有 `// todo`，随后返回空响应，**没有实际副作用**，不能记作“刻意放开”。它已在 2026-11-26（`f7c64800`）随路由和 OpenAPI 条目删除。`/api/pump/messages`、`/api/comm/messages` 已于同日补 `unsafeEndpointsBlocked()`；当前 HTTP 只剩 4 个 POST，全部过二次门。
3. 修 `model!!`（安全解构 + 型号未知时跳过写 pref）。

**判据**：`PumppanPumpModelTest` 断言「诊断接口能读到覆盖态并一键清除」；覆盖生效时普通页面横幅必现（横幅已存在）；`onPumpModel(null)` 不崩；绕过面清单覆盖 Debug 页 32 处直发 + HTTP 5 个写端点，每条标 `intentional / 已被挡 / 待接`。

### G1-补 危险指令页的口令闸（你的下一步；本方案只给设计要点）

**现象**：`DangerousCommands` 页目前是「进得去就能改」——没有门槛，误触和他人随手点的成本都是零。这一页恰好就是唯一该有门槛的地方，所以闸设在这里是对的（**入口闸**，不是发送闸）。

**设计要点**（按重要性，五条）：

1. **闸在入口，不在调用点**。只在进入 `DangerousCommands` 前校验一次；页面内的开关、以及它们背后的直发都不再重复校验。这与 §8 第 2 条一致：入口一次，内部全开——否则又会退回「每处豁免」的老路。
2. **口令是会话级**，不是永久布尔：进页面输一次，退出或进程重启即失效。与覆盖「可一键清除」的语义对齐，也让「忘了关」不可能发生。
3. **口令明写在源码里（已拍板）**。理由：这是开源程序——**能找到常量的人**本来就有编译能力，他会直接用口令，而不是去改包重签；**找不到的人**已经被拦住。所以不做 base64/混淆/salt+hash 这类「看起来更安全」的处理：它挡不住能改包的人，却会让读源码的人误以为这里有一条安全边界。威胁模型要在页面说明里写清——挡的是「误触 / 他人顺手点」，不挡能改包的人。
4. **退路必须显式**。你那句「有人非要跳过密码，那一定是有理由」应落成：跳过路径存在，但留一条 `DiagMonitor` 事件（时间 + 来源），不要做成「绝对绕不过」——绝对绕不过的结果是，真需要时只能改代码重装。
5. **忘记口令不再是问题**（这是明文的额外好处）：源码里就是唯一事实源，页面只需一句「口令见 `<文件>` 的常量」。不必用「清 App 数据」这种连配对一起丢的狠办法，也不必留隐藏重置入口（那本身就是绕过面）。

**判据**：未认证进入该页时 3 个开关全部**不可改**（不是只隐藏）；跳过留痕依赖诊断端点，但该端点已随 `DIAG-TEMP` 下线（2026-11-26），恢复诊断包后再启用；口令常量在全仓只有一处定义（说明它真是单一事实源）。不做输错次数延迟——威胁模型里没有暴力猜这一项。

### G2 消息路由两份，9 条 path 同名出现（`confirmed`，结构）

**现象**：`MainActivity` 和 `CommService` 各自维护一张 `MessagePaths` 分发表。本次测量：Activity 31 条 / 分发表 287 行 + 泵报文分发约 390 行；Service 32 条 / 分发表 197 行；**两边都出现的 9 条**：`TO_SERVER_BOLUS_CANCEL`、`TO_SERVER_BOLUS_REQUEST_PHONE`、`TO_SERVER_COMM_STARTED`、`TO_SERVER_PUMP_FINDER_STARTED`、`TO_SERVER_REQUEST_SERVICE_STATUS`、`TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED`、`TO_SERVER_SET_PAIRING_CODE`、`TO_SERVER_STOP_COMM`、`TO_SERVER_WRITE_CHARACTERISTIC_FAILED_CALLBACK`。

**影响**：同一 path 的语义有两个实现点，改一处忘一处不会编译失败，只会「有时生效有时不生效」；且 Activity 的分发表只有 `CommServiceIntegrationTest` 覆盖 Service 一侧，Activity 一侧零覆盖（`mobile/src/test` 与 `androidTest` 里没有任何 `MainActivity` 用例）。

**修法**：抽 `PhoneMessageRouter` + `PumpEventRouter` 两个纯函数（输入 path/bytes/上下文端口，输出动作），Activity/Service 只保留「Android 装配 + 调路由」。9 条同名项按实际方向判归属：7 条发送/接收两端判给服务侧；`COMM_STARTED` / `PUMP_FINDER_STARTED` 是 Service 发送、Activity 接收，保留两端各自消费；`SET_PAIRING_CODE` 判给 Activity，Service 侧只剩日志的空接收应删。**不改 `MessagePaths` 与 `CommServiceCodes`**（O 清单第 3 条已定稿）。

**判据**：路由器单测覆盖 ≥20/31 条 path（含 9 条同名项的归属断言）；`MainActivity` 主流程压到 120 行以内；两边 path 集合的交集只剩白名单。

### G3 `DataStore` 是事实上的全局总线，但没有写者契约（`confirmed`，结构 + 契约）

**现象**：`DataStore` 有 **100 个 `MutableLiveData`**，**54 个文件**引用它；写入集中在这几处（本次测量）：`MainActivity` 120 处、`BolusWindow` 42 处、`TempRateWindow` 9 处、`BolusConditionPromptRegion` 9 处、`BolusDialogs` 2 处、`HistoryLogSyncProgressBar` 1 处。

**影响**：

- 查询层说「谁写」是它自己的事，但上游页面（`BolusWindow` 是一个 520 行、还在 `Landing` 的 `BOLUS_WINDOW` 分支里可达的旧弹层）直接写 42 个字段——这 42 个字段的「新鲜度」就绕开了协调器；
- O6 想把 `notificationBundle` 的写入权迁回查询层，但如果没有写者契约，迁完还会有人写回去；
- 也没有任何机制能回答「这个字段最后一次是谁写的」。

**修法**：不追求一次改架构，先立一条**可执行**的契约：

1. 新增 `PumpStateWriter`（服务侧唯一写入口），在 debug 构建里让所有直接 `dataStore.x.value =` 打 `IllegalStateException` 或至少一条强日志，把现存写点全部暴露出来；
2. 按「服务写 / 页面只读」的顺序收敛：`MainActivity` 的 120 处属于装配，允许保留但必须走 `PumpStateWriter`；`BolusWindow`/`TempRateWindow` 的写入改为发一条意图消息、由服务回填；
3. 旧弹层如果确定要删（见 G6），这 42 处随之消失，可先冻结不再新增。

**判据**：非 `MainActivity`/非 `PumpStateWriter` 的 `dataStore.*.value =` 写点为 0（过渡期白名单 ≤2 且逐条写理由）。

### G4 查询层反向依赖 UI，且「首刷补拉」被抄了 12 份（`confirmed`，结构）

**现象**：

- `query/QueryDomainRequests` 直接 `import com.jwoglom.controlx2.presentation.screens.sections.dashboardTier2Commands / dashboardTier3Commands / cgmStatusCycleCommands / controlIQSettingsCycleCommands / profileActionsCommands`——**数据域登记表依赖页面里的命令清单**，而这个包的另外一部分（`PumpCommandPort` / `PumpQueryService` / `PumpTopic`）在 `:shared` 里，同名包被拆在两个模块；
- 12 个文件各写一份 `waitForLoaded()`：`while(true)` + 250ms 轮询字段是否到齐 + 每 2500ms 补一次 `CACHED`（`Actions`、`BolusWindow`、`CartridgeActions`、`CGMActions`、`ControlIQSettingsActions`、`Dashboard`、`Notifications`、`ProfileActions`、`QuickBolusSettingsActions`、`SafetyLimitsActions`、`SoundSettingsActions`、`TempRateWindow`）。

**影响**：命令清单属于「发什么」，是查询层的输入；现在它在 UI 里，导致「改一条命令要动 presentation，协调器才知道」。首刷补拉 12 份意味着 12 套超时/重试语义，任何一次调整都要改 12 处，且没有一处被单测覆盖。

**修法**：命令清单下沉到 `query`（`QueryDomainRequests` 自带 `forDomain` 已有雏形，把页面那 5 个函数搬进来、presentation 反向引用）；首刷补拉抽 `FirstPaintLoader`（参数：目标字段集合、超时、退避），页面只声明「我要哪些域」。

**判据**：`query` 包对 `presentation` 的 `import` 数为 0（用 `grep` 作为 CI 检查）；`waitForLoaded` 实现只剩 1 份；≥2 个页面的首刷行为有单测。

### G5 配置面「有 schema，没消费者」（`confirmed`，契约）

这是本次最值得记的一条：**配置在承诺行为，代码没有执行者**。

**证据一：查询策略 8 段，只 3 段有运行期消费者。**

`shared/assets/query-policy/base.json` 的 `default` 有 8 段：`topics / freshness / states / budget / events / reconnect / switches / flap`。全仓检索访问点（排除 `QueryPolicy.kt` 与 `QueryPolicyLoader.kt` 自身）：

| 段 | 运行期消费者 | 结论 |
|---|---|---|
| `topics` | `QueryCoordinator` | 有效 |
| `states` | `CommService::flap/states`、`CgmQueryGate` | 有效（2 个开关已接） |
| `flap` | `CommService` | 有效 |
| `budget`（perMinute/burst/degradeOrder/protectPriority） | **无** | 只出现在 `effectiveValues()`，即 `/api/query/stats` 会显示「每分钟 10 次预算」，实际没有限流 |
| `freshness`（freshMs/staleMaxMs/unavailableAfterMs） | **无** | 同上 |
| `events`（topics/cooldownMs） | **无** | 同上 |
| `reconnect`（probeTopics/probeDelayMs/…） | **无** | `DEFAULT_RECONNECT.probeTopics` 还引用了 `STATUS_BATCH`——一个不存在的域 |
| `switches`（4 个布尔） | **无** | 同上 |

**证据二：21 个 topic 里 3 个没有对应域。** `base.json` 的 topic 集合含 `ACTIONS`、`HOME_MIRROR`、`STATUS_BATCH`，而 `QueryDomainRequests.forDomain` 没有这三个分支——协调器 tick 到它们只会拿到空列表。

**证据三：通知策略 8 个 entry，只 3 个被读。** `notification-policy/base.json` 声明 `connection.alert / bolus.progress / bolus.failure / bolus.unknown / scheduled.progress / update.app / maintenance / noise.query`；全仓 `spec()/thresholdsFor(NotificationRegistry.KEY_*)` 的调用点只出现 `BOLUS_PROGRESS`、`BOLUS_FAILURE`、`BOLUS_UNKNOWN`（另加 `service.bolusStatusTtlMs` 一处）。其余 5 个改了配置不会有任何效果。

**证据四：同一类参数两套来源。** `SettingsQueryBackoff` 的 60s/900s 仍是代码常量，而同语义的 gate 参数已经在 policy 里；`BolusLimits.Default` 被 **25 处**当默认参数用，一旦调用方漏传，就会静默回到硬编码的 25U/50 步进（与本次会话前定下的「业务层禁止硬编码字面量」直接冲突）。

**证据五：四套 loader 各写各的。** `QueryPolicyLoader`（616 行）、`NotificationPolicyLoader`（486 行）、`PumpCapabilities`（402 行）、`BleLinkPolicy`（258 行）。只有前两个带诊断（missing/clamped/typeMismatch/rejected）；`PumpCapabilities` 与 `BleLinkPolicy` 的兜底逻辑各写一遍，读不出「哪些键缺失、哪些被钳位」。`QueryPolicyLoader` 里那套 `Reader` 已经是事实标准，另外三个没有复用。

**修法**（核心是「删或接」，不做第三种）：

1. **每个配置键必须有消费者，否则删。** `budget/freshness/events/reconnect/switches` 五段：要么这一版就接上（预算可由协调器 tick 直接执行，成本最低），要么从 JSON 与 `effectiveValues()` 同时删掉。**保留「显示但不执行」是最坏选项**，它会让下一个接手的人以为限流已经存在。
2. **topic 表与域表对齐**：`ACTIONS/HOME_MIRROR/STATUS_BATCH` 补 `forDomain` 分支，或从策略删；`DEFAULT_RECONNECT` 里的 `STATUS_BATCH` 一并清理。
3. **统一 loader**：抽 `PolicyJsonReader`（缺键、钳位、类型错、未知键、被拒键的统一诊断 + `composedFrom`），四个 loader 都走它；`PumpCapabilities` / `BleLinkPolicy` 补上 `PolicyDiagnostics` 等价物，并进 `/api` 的 effective 段。
4. **默认参数清零**：`BolusLimits.Default` 从函数签名里拿掉，改为必传（编译期就能发现漏传）。
5. **加一条 CI 断言**：`effectiveValues()` 的每个 key 必须在「消费者映射表」里有落点，新键要么同步接上、要么写进「未接线」清单。

**判据**：`/api/query/stats` 的 effective 段每个 key 都能指到一个消费点；新增 policy key 无法「只加 JSON」通过检查；`BolusLimits.Default` 引用数降为 0（仅保留 `forModel` 内部一处）。

### G6 单源化只做了一半：默认值、状态模型、旧轨都还在（`confirmed`，结构）

- **`BolusLimits.Default` 25 处**（同 G5 证据四）。
- **同一个会话有三份状态**：`BolusSessionHolder`（355 行，唯一可变状态）、`BolusEpisodeTracker`（401 行，笔级状态机）、`PumppanBolusNotifier` 自己的 10 个 `var`（`immediateMilliunits / extendedMilliunits / delivered* / startTimeText / dismissedBolusId / terminalShown / …`）。前两者是纯函数层（好），第三份是「从报文里再抓一遍事实」——它和 `BolusDeliveryEvidence` 是两套解析。
- **两条 UI 轨同时可达**：`BolusRouter` 是干净的唯一开关（这点做得对），但 `bolusUiV2` **默认 false**，所以默认走 legacy；legacy 的 `BolusWindow` 仍在 `Landing` 的 `BOLUS_WINDOW` 分支里可达，并保留自己的 250ms 轮询与 42 处写。通知同理：`BolusNotifications`（写死 `NOTIFICATION_ID = 3001`）与 `PumppanBolusNotifier`（走 `NotificationRegistry`）并存。
- **首刷 12 份**（同 G4）。

**影响**：每改一次大剂量语义，要同时改「状态机 + 通知 facts + legacy 通知」，三处任一漏改就是真机行为不一致。这也正是 O3 迟迟收不了尾的根因。

**修法**：给双轨一个**明确的退出判据**，而不是「未拍板就一直并存」：V2 全量打开 → 一轮真机回归（含延展/取消/断连）→ 删 legacy 与对应写点。在此之前，`PumppanBolusNotifier` 的 facts 只允许从 controller 快照读，禁止再自行解析报文。

**判据**：`BolusWindow` 引用数降为 0 且 `Landing` 删除该分支；notifier 内 `var` 事实字段降为 0（全部来自 `BolusDelivery`）；`bolusUiV2` 默认值与代码里实际主路径一致。

### G7 基线是红的，且红在 O3 的靶心上（`confirmed`）

`:mobile:testReleaseUnitTest` 本次跑出 **479 个用例、1 个失败**：

```
PumppanBolusSnapshotTest.dualExtendedRunning_usesExtendedTitleAndExtendedDose
expected:<2131624153> but was:<2131624151>   (title_extended vs 实际取到的 delivering 标题)
```

**根因（已定位，`confirmed`）**：`PumppanBolusSnapshot.toContent()` 为了复用 `contentFor()`，合成一个 `BolusDelivery`，但**没有传 `hasExtendedLeg`**（该字段默认 `null`）；而 `BolusLegRules.isExtendedRunning()` 的判定是 `hasExtendedLeg == true || (hasExtendedLeg == null && !hasImmediateLeg)`。于是「双波、立即段已结束、延展段在跑」这种状态永远判不出 EXTENDED，落回「输注中」文案——纯方波能过（因为 `hasImmediateLeg=false`），双波不行。

**影响**：双波延展段的常驻通知文案错误（用户看到的是「正在输注」而不是「延后段正在输注」）。不影响剂量下发，属正确性/文案层，但**它位于 O3 要改的那个文件里**：O3 若不先修这条，等于在红的基线上继续叠改动。

**修法**：`toContent` 在 `extendedRunning=true` 时显式传 `hasExtendedLeg = true`；补三条纯函数用例（双波立即段 / 双波延展段 / 纯方波），把「合成快照」这个容易造出非法状态的手法在注释里写清约束。

**判据**：479 全绿，且 `PumppanBolusSnapshotTest` 用例数从 5 增到 ≥8。

---

## 4. 责任闭合：G1 的账（默认路径受控，绕过面已集中）

首版这里记的是「X2 只读不是代码保证」。按修订一/二改成「**默认路径受控，绕过面已集中但入口不止一个**」。仍然按规矩逐格填，因为这仍是跨「偏好 → 型号判定 → 闸门 → 发送 → 泵端」的效果主张。

| 对象/范围 | 触发者 | 当前装配/开关 | 实际执行者 | 成功副作用与观察点 | 失败是否返回且被检查 | 重试/重放来源 | 不能覆盖的对象 | status |
|---|---|---|---|---|---|---|---|---|
| 「默认路径下 X2 的控制项是关的」 | 无（未开覆盖） | `pumppanModelOverride == null` | `determinePumpModelFromName` 按蓝牙名返回 TSLIM_X2 → `CapabilityTable` 空集 | 17 处 `canControlPump` 全 false；临时率按钮不出现 | 纯布尔，无失败路径 | — | 不覆盖「蓝牙名被改过」的异常场景 | **confirmed（代码级）** |
| 「开了覆盖，普通页面也会放行」 | 调试页 `PumppanPumpModel.set(MOBI)`（或启动 `apply` 重灌） | `pumppanModelOverride` 进程级 `@Volatile`；值在 SharedPreferences | `determinePumpModel` 优先返回覆盖值 → 17 处闸门放行 | 按钮可点、`createNotification` 的临时率按钮出现；`PumppanModelOverrideBanner` 提示 | 无返回值可检查 | 无重试概念 | 不覆盖 `determinePumpModelFromName`（仍返回 X2）；不覆盖泵端限制 | **confirmed（代码级）** |
| 「点下去会发到泵上」 | 用户点击 | `TO_PUMP_COMMANDS`→`sendPumpCommMessages`→`PumpCommHandler::command` | 签名/加密/连接检查，**无型号检查（且按修订一不再加）** | 报文进 BLE 写特征值；`PumpQueryService`/`DiagMonitor` 有计数 | 失败在 `onWriteCharacteristicFailed` 回调 | 无 | 不覆盖泵端是否接受（泵自身限制仍生效） | **confirmed（代码级）**；真机送达率 = unknown |
| 「Debug 页的越权开关」 | 设备持有者点「Debug → 危险指令」 | 无门槛（最后加口令闸，见 G1-补） | `DangerousCommands` 页 **3 个开关**（2026-11-26 复核）：`PumppanPumpModelRow` / `unsafe-raw-commands` / `scheduledAutoSend`（后者开启前弹一次二次确认）；`DiagMonitor` 已随 DIAG 下线 | 覆盖态、raw 放行、定时不确认即发 | 无失败路径（都是 pref） | 无 | 不覆盖 `unsafe-raw-commands` 对 Debug 页直发的约束（它本就不约束） | **confirmed（代码级）** |
| 「HTTP 的写端点」 | 局域网调用方 | `httpDebugApiEnabled` 默认关 + Basic 认证；**4 个 POST 全部再过 `unsafeEndpointsBlocked()`**（2026-11-26） | `/api/pump/messages`、`/api/pump/raw-command`、`/api/pump/bolus-probe`、`/api/comm/messages` | 可下发报文 | 缺偏好时 403；无凭据 401；未开 unsafe 时 403 | 无 | 不覆盖「开着 API 且知道凭据 + 已开 unsafe」的场景 | **confirmed（代码级）**；`debug-write` 已删除 |

结论：**绕过面已集中在一处（`DangerousCommands` 页），需要设备持有者主动操作**——这不是安全漏洞，是测试设施。本项主张三件事：① 覆盖状态别默默粘住（(b) 诊断页一键清除，已拍板）；② 这一页的入口加**口令闸**（最后做、口令明文，要点见 G1-补）；③ 绕过面写成清单（§9 V2），其中 HTTP 的 `pump/messages`、`comm/messages` 未接 unsafe 门，标 `待接`；`debug-write` 是空实现，标 `空实现`；`DangerousCommands` 页仍是口令闸对象，入口一次、会话级。

---

## 5. 与 O1–O7 的关系（不重开，只定序）

| 既有条目 | 本方案怎么处理 |
|---|---|
| **O1**（定时大剂量绕过安全上限，代码已落） | 与本方案 G1 分开：**O1 不依赖任何发送层闸门**，它的判据仍是「模型层上限校验 + 泵端兜底」。G1 只剩「覆盖粘性 + `model!!`」两件小事，可与 O1 并行，不构成 O1 的前置 |
| **O2**（定时通知发后不管） | 并入本方案 G6 的「通知会话契约」。契约（创建→更新→结束→保留多久→谁撤）必须先写，再谈补发 |
| **O3**（V2 通知无超时/收尾） | **必须先修 G7 的红测**（同一个文件、同一段映射），否则 O3 是在红基线上叠改动 |
| **O4**（通知页反射查 207×2，已落） | 无需动，已闭环 |
| **O5**（大文件 + 业务规则在 Composable 里） | 并入 §6 W3 的结构项：只搬 `ScheduledBolusTab` 的「执行态行 + 校验→文案」，不搬交互 |
| **O6**（通道/ID/requestCode 无登记处） | `NotificationRegistry` 已存在，**O6 的前半段其实已完成**；缺的是「renderer 必须走登记表」——本次仍测到 **8 个文件**各自 `NotificationChannel(...)`、`BolusNotifications` 仍写死 `3001`。本方案把它降级为 G6 的一条附项：新代码只能拿 registry 常量，旧通道 ID 不改值 |
| **O7**（临基绕过 Basal Rate Limit，代码已落） | 与 G1 无耦合：**G1 不再提供任何兜底**（不加闸）。O7 仍以 profile 基准收敛 + 泵端 56T 兜底为准，验证时不要指望发送层拦住 |

**本次新增、O1–O7 未覆盖的**：G1（「能绕过」的面有三处 + 覆盖粘在 prefs 里；**不含**「应加发送层闸」这一已被撤回的主张）、G2（双路由）、G3（DataStore 写者契约）、G4（查询层反向依赖 UI）、G5 的证据一/二/三（查询与通知策略的「死配置」）、G6 里的三份状态与双轨退出判据、G7（红测及其根因）。

**O1–O7 覆盖过、本次不重复的**：安全上限取数单源、临时率百分比基准、通知文案单源、格式化统一、X2 只读这一产品决定本身。

---

## 6. 施工顺序

三波，每波独立可验、可回退。**顺序不是按 ROI 排，而是按「返工最小」排**：先关不关就会污染后续所有改动的边界。

### W1 定真值与绕过面（改动小、判据硬，先做）

| 序 | 项 | 锚点 | 工作量 | 风险 |
|---|---|---|---|---|
| 1.1 | 修 G7 红测 + `toContent` 传 `hasExtendedLeg` | `bolus/PumppanBolusSnapshot.kt::toContent` | 0.5 天 | 极低（纯函数 + 用例） |
| 1.2 | 覆盖生命周期 (b)：诊断页显示「覆盖中」+ 一键清除 | `PumppanPumpModel::apply/set`、`PumppanPrefs::pumpModel` | 0.5 天 | 低（已拍板 (b)） |
| 1.3 | 绕过面清单成文：Debug 页直发 + HTTP 5 个写端点逐条标注 | `Debug.kt`（32 处 `sendPumpCommands`）、`HttpDebugApiService::unsafeEndpointsBlocked` | 0.5 天 | 低（只标注，不改行为） |
| 1.4 | `model!!` 安全解构 | `PumpCommHandler::onPumpModel` | 0.25 天 | 低 |
| 1.5 | ~~口令闸~~ → 移到 §6 末「调试期结束后」一批（已定：最后做、口令明文） | `DangerousCommands.kt`、`Prefs` | 见 W4 | — |
| 1.6 | ~~`debug-write-bt-characteristic` 接进 unsafe 门~~ → 复核为空实现（只有 `// todo` + 空响应），不是“刻意放开”；安全收口时删路由，或先实现再决定是否接门 | `HttpDebugApiService::handlePumpDebugWriteBtCharacteristic` | 0.15 天 | 低：当前无实际写入，不构成绕过 |

### W2 关入口与状态（结构性改动，收益最大）

| 序 | 项 | 锚点 | 工作量 | 风险 |
|---|---|---|---|---|
| 2.1 | 抽 `PhoneMessageRouter` / `PumpEventRouter`，9 条同名项定归属 | `MainActivity`（31 path）、`CommService`（32 path） | 2–3 天 | 中高：Activity 侧零测试，搬之前先补 9 条同名项的行为快照测试 |
| 2.2 | `PumpStateWriter` + debug 断言，暴露 120/42 处写点 | `presentation/DataStore.kt` 及其写入方 | 1 天（先只加断言）+ 后续收敛按页推进 | 中：`BolusWindow` 42 处要么删（走 2.3/3.2），要么迁 |
| 2.3 | 命令清单下沉 + `FirstPaintLoader` 统一 12 份首刷 | `query/QueryDomainRequests`、12 个页面 | 1.5 天 | 低（行为等价改写，可用现有 `waitForLoaded` 做对照） |

### W3 收配置与旧轨（清理类）

| 序 | 项 | 锚点 | 工作量 | 风险 |
|---|---|---|---|---|
| 3.1 | 配置「删或接」：5 段策略二选一；3 个死 topic 对齐 | `query-policy/base.json` + `QueryPolicyLoader` | 1–2 天 | 低（删是安全的；接预算需真机看时序） |
| 3.2 | 统一 `PolicyJsonReader`，四个 loader 共享诊断 | 4 个 loader | 1.5 天 | 中：`PumpCapabilities` 被 O1/O7 依赖，改完必须重跑安全判据 |
| 3.3 | `BolusLimits.Default` 默认参数清零（25 处） | `bolus/state/*`、`scheduled/*` | 0.5 天 | 低，编译期即暴露 |
| 3.4 | 双轨退出：V2 默认开启 → 真机回归 → 删 legacy | `BolusRouter`、`BolusWindow`、`BolusNotifications` | 需真机 | 中：`bolusUiV2` 默认值一变就是行为变更，要单独发一版 |
| 3.5 | 通知 renderer 收口到 registry（8 处通道创建 → 1 处） | `NotificationRegistry` + 6 个 notifier | 1 天 | 低（**不改已发布通道 ID**） |

### W4 调试期结束后（不排期，只留位）

| 序 | 项 | 锚点 | 工作量 | 风险 |
|---|---|---|---|---|
| 4.1 | 危险指令页口令闸：**最后做、口令明文常量**（设计要点见 §3 G1-补） | `DangerousCommands.kt`、`Prefs` | 0.5 天 | 极低：无 hash、无持久态、无恢复路径问题 |
| 4.2 | `debug-write-bt-characteristic`：复核为空实现，删路由或实现后接 `unsafeEndpointsBlocked()`；`pump/messages`、`comm/messages` 补 unsafe 门 | `HttpDebugApiService` | 0.15 天 | 低：先确认没有常跑脚本依赖 |

总量（不含真机、3.4 的回归与 W4）：**约 10–12 个工作日**。其中 W1 约 1.5 天（1.1–1.4），W2 约 4.5–5.5 天，W3 约 4–5 天；W4 两件共约 0.65 天，不排期。

---

## 7. 最小回归集

每波结束都要跑，且这四条是**必须绿**的硬门槛：

1. `:shared:testDebugUnitTest`（现 30/30）
2. `:mobile:testReleaseUnitTest`（现 479 跑出 1 红 → W1.1 后必须全绿）
3. `PumppanPumpModelTest` + `PumpDeviceNameUtilTest`（覆盖生命周期与型号判定）
4. `:mobile:assembleRelease` + `:wear:assembleRelease`（双 APK 通协议；`MessagePaths`/`CommServiceCodes` 不动）

真机取证项（不进仓库，产物放 `D:\Programming\temp`）：O1/O7 的上限拒绝、3.4 的延展/取消/断连回归。**不再有「发送层只记录一轮」这项**——按修订一已撤回。

---

## 8. 明确不做

与 O 清单第 3 节一致，另外补四条本方案自己也**不**做：

1. 不放开 X2 能力门控（产品决定）。本方案不改变门控结论，也不加闸。
2. **不在发送层（`PumpCommHandler`/新 Gateway）给 Debug 页或 raw API 加能力闸门，也不在页面内逐按钮校验。** 理由：Debug 页的功能本身就是「刻意越过安全限制做测试」，闸门会天天被豁免，最终只剩装饰。门槛只设一处——`DangerousCommands` 的**入口**（见 §3 G1-补）。
3. 不改 `MessagePaths` / `CommServiceCodes`（双 APK 互通协议）。
4. 不变更已发布通知通道 ID（用户通知偏好会丢）。
5. 不删 `USE_NEW` 双轨开关本身，只给双轨一个退出判据（3.4）。
6. 不做「架构大重构」：不引入 DI 框架、不重写 DataStore、不把 `com.pumppan` 并回 `jwoglom`。本次所有修法都是「收一处入口 + 删一批重复」，任一条可独立回退。
7. 不动 `VicoCgmChart`（2261 行）与 `Debug.kt`（2629 行）的内部实现——它们大，但不在返回路径上；Debug 页只做「绕过面标注」，不搬代码。
8. **`debug-write-bt-characteristic` 复核为空实现（只有 `// todo` + 空响应），不是已放开的测试设施。** 安全收口时删路由或实现后接门；`pump/messages`、`comm/messages` 缺 `unsafeEndpointsBlocked()`，应补。口令闸同样不在里程碑内——最后做。

---

## 9. 未知与待验证

| # | 未知 | 为什么现在不敢下结论 | 最小验证动作 |
|---|---|---|---|
| V1 | 口令的作用范围：只管 `DangerousCommands` 页，还是也管 HTTP 写端点（后者自有 Basic auth） | 两套凭据并存会变成「改一处忘一处」；统一成一个口令又要把 HTTP 认证改掉 | 建议取 (a) 只守 UI 入口、HTTP 沿用 Basic auth；若坚持统一，需先定 HTTP 端如何携带口令 |
| V6 | ~~忘记口令的恢复路径~~ | **已消解**：口令明文写在源码，源码即唯一事实源，页面留一句指引即可 | 无需验证 |
| V2 | Debug 页里哪些按钮算「刻意越权」，哪些只是「历史遗留没接闸门」 | 代码只能看出它们直发请求、绕过闸门，看不出意图 | 逐条读 Debug 页 32 处 `sendPumpCommands`，标 `intentional` / `待接闸门`，产出 W1.3 的清单 |
| V3 | legacy 删除后 `BolusWindow` 的 42 处写入是否会带走某些「只有旧弹层才会更新」的字段 | 未逐字段比对 `BolusWindow` 写的是哪 42 个 key、新路径是否都覆盖 | 导出 42 个 key 清单，与 `DataStore` 的 100 个字段求差，逐个标「新路径有/无」 |
| V4 | `budget` 接上后会不会与「保底档」冲突（保底要求到期必发，预算要求全局限流） | 策略里 `P0_FLOOR` 在 `protectPriority` 白名单，但协调器没实现预算，冲突只在纸面上 | 用现成 `QueryPolicy` 单测构造「保底到期 + 预算已满」场景，先定语义（保底优先），再实现 |
| V5 | 文档漂移的实际影响面（除 strings 计数、README 索引、APK 大小外还有多少处） | 只抽查了三处 | 写一个脚本把「文档里的数字」与「仓库实测」比对，输出差异清单，再决定哪些数字从文档移走 |

---

## 10. 证据索引（本次测量的复现方式）

```powershell
cd D:\Programming\controlX2-i18n_pumppan

# 规模
Get-ChildItem mobile\src\main\java,shared\src\main\java,wear\src\main\java,pumpcomm\src\main\java -Recurse -Filter *.kt |
  ForEach-Object { (Get-Content $_.FullName | Measure-Object -Line).Lines } | Measure-Object -Sum

# 双路由重叠
$f='mobile\src\main\java\com\jwoglom\controlx2'
((Select-String -Path "$f\MainActivity.kt" -Pattern 'MessagePaths\.([A-Z_0-9]+)' -AllMatches).Matches.Groups[1].Value | Sort-Object -Unique) |
  Compare-Object ((Select-String -Path "$f\CommService.kt" -Pattern 'MessagePaths\.([A-Z_0-9]+)' -AllMatches).Matches.Groups[1].Value | Sort-Object -Unique) -IncludeEqual -ExcludeDifferent

# DataStore 字段与写入点
(Select-String -Path "$f\presentation\DataStore.kt" -Pattern 'MutableLiveData' -AllMatches).Count
Get-ChildItem $f -Recurse -Filter *.kt | Select-String -Pattern 'dataStore\.([a-zA-Z0-9_]+)\.value =' -AllMatches |
  Group-Object Path | ForEach-Object { "{0} {1}" -f $_.Group.Matches.Count, $_.Name }

# 策略消费者
Select-String -Path shared\src\main\assets\query-policy\base.json -Pattern '"topics"' -Context 0,25

# 单测基线
Remove-Item Env:\CI -ErrorAction SilentlyContinue
$env:JAVA_HOME='D:\winapps\jdk-21.0.12.1'; $env:GRADLE_USER_HOME='D:\winapps\.gradle'
.\gradlew :shared:testDebugUnitTest :mobile:testReleaseUnitTest --offline --console=plain
```

锚点清单（按本文出现顺序）：

- `shared/util/PumpDeviceNameUtil.kt` → `pumppanModelOverride` / `determinePumpModel` / `determinePumpModelFromName`
- `mobile/.../PumppanPumpModel.kt` → `apply` / `set`
- `shared/capability/CapabilityTable.kt` → `MOBI_ALLOWED` / `TSLIM_X2_ALLOWED` / `allows`
- `mobile/CommService.kt` → `createNotification`（`canControlPump` + `SetTempRateRequest`）、`TO_PUMP_COMMANDS`、`sendPumpCommMessages`、`startQueryObservation`（`dispatchedDomains` 18 项）
- `pumpcomm/PumpCommHandler.kt` → `onPumpModel`（`model!!` 待修）、`command`（**本轮不在此加闸**，见 §8 第 2 条）
- `mobile/HttpDebugApiService.kt` → 4 个 POST 写端点，全部过 `unsafeEndpointsBlocked`
- `mobile/.../presentation/screens/sections/DangerousCommands.kt` → 3 个高风险开关（`PumppanPumpModelRow` / `unsafe-raw-commands` / `scheduledAutoSend`）；`DiagMonitor` 已下线
- `mobile/MainActivity.kt` → `handleMessageReceived`、`onPumpMessageReceived`
- `mobile/.../query/QueryDomainRequests.kt` → 反向 import 5 个 presentation 命令清单；`forDomain`
- `mobile/.../query/QueryPolicy.kt` → `budget` / `freshness` / `events` / `reconnect` / `switches` / `effectiveValues`
- `mobile/.../query/QueryPolicyLoader.kt` → `DEFAULT_BUDGET` / `DEFAULT_RECONNECT` / `Reader`
- `shared/.../notification/NotificationPolicy.kt` → `spec` / `thresholdsFor`
- `shared/.../notification/NotificationRegistry.kt` → 8 个 `KEY_*`、`SCHEDULED_CHAIN_NOTIFICATION_ID`
- `mobile/.../bolus/BolusNotifications.kt` → `contentFor`、`NOTIFICATION_ID = 3001`
- `mobile/.../bolus/PumppanBolusNotifier.kt` → `toContent`（未传 `hasExtendedLeg`）、10 个事实 `var`
- `mobile/.../bolus/state/BolusLegRules.kt` → `isExtendedRunning`（`hasExtendedLeg == true || (null && !hasImmediateLeg)`）
- `mobile/.../bolus/state/BolusDelivery.kt` → `hasExtendedLeg: Boolean? = null`
- `mobile/.../bolus/state/BolusLimits.kt` → `Default`（被 25 处当默认参数）
- `mobile/.../presentation/screens/sections/BolusWindow.kt` → 42 处 `dataStore.*.value =`、自建 250ms 轮询
- `mobile/.../presentation/screens/Landing.kt` → `BottomScaffoldState.BOLUS_WINDOW` 分支
- `mobile/.../bolus/BolusRouter.kt` → `bolusUiV2` 默认 false

---

## 11. 主线审读结论（2026-11-21，pumppan 执行侧）

> 审读基准：原稿写于 `6d5aaf09`；审读期间已落两处修复，当前 HEAD 为 `9a849ad1`。
> 本节只回答「哪些成立、哪些要改顺序、怎么并进既定路线」，不改写上文原稿。

### 11.1 总判断

缺口分析基本成立，**不建议照原稿 W1 → W2 → W3 → O1–O7 的顺序执行**。原稿把「结构收口」当成独立第一波，但 G2/G3 是横跨大剂量与查询的横切面：在域语义稳定前抽路由/写者契约，等于同一批文件搬两次、回归两遍。

既定路线（CGM 抓包 → 大剂量收口 → 查询收口 → 安全收口 → 细化补漏）方向正确；原稿中真正该提前的只有 **G7、`model!!` 与型号覆盖一键清除** 三项小时级工作，其余横切面后移。

### 11.2 已独立核验的事实

| 条目 | 核验结果 | 判断 |
|---|---|---|
| G7 | 实跑 `PumppanBolusSnapshotTest`：9 项 1 红，失败用例与断言位置和原稿一致；根因是 `toContent()` 合成 `BolusDelivery` 时未传 `hasExtendedLeg` | 成立，已修 |
| 全量单测 | `:mobile:testReleaseUnitTest` 原为 479 跑 1 红 | 成立，修后 479/479 |
| G2 | Activity 31 条 path、Service 32 条、同名 9 条 | 计数成立；方向复核后只有 1 条空接收，其余是收发两端，不是 9 条双处理（§12.1） |
| G3 | `DataStore` 100 个 `MutableLiveData`、54 个引用文件、12 份 `waitForLoaded` | 成立 |
| G4 | `QueryDomainRequests` 反向 import 5 个 presentation 命令清单 | 成立 |
| G5 | `budget/freshness/events/reconnect/switches` 无运行期消费者；21 个 topic 中 3 个无 `forDomain` 分支 | 成立 |
| G6 | `bolusUiV2` 默认 false；`BolusNotifications` 与 `PumppanBolusNotifier` 并存 | 成立 |
| G1 | 覆盖值持久化并在进程启动重灌；`onPumpModel` 存在 `model!!` | 成立 |

### 11.3 采纳

1. **G7 立即修**：0.5 天级、纯函数、红基线不能继续叠大剂量改动。
2. **G5「每个配置键必须有消费者，否则删」**：这是查询收口的硬判据；先删死配置，再讨论预算/新鲜度是否真接。
3. **G6「双轨必须有退出判据」**：三份状态（controller / EpisodeTracker / notifier 自己的 `var`）就是大剂量返工源，应并入大剂量收口。
4. **G3「先立写者契约」**：但契约的验证手段不能只靠 debug 断言（装机是 release），应改为 CI grep + 评审规则 + 运行期计数。
5. **G1「不加发送层闸、只收入口」**：与原稿修订一一致；口令闸最后做、明文写源码，不属本期。

### 11.4 修正顺序

| 原稿项 | 归属阶段 | 处理 |
|---|---|---|
| G7 | 大剂量（提前到现在） | 已修，补回归 |
| G1 `model!!` | 大剂量/稳定性（提前到现在） | 已修，未知型号跳过 wear 推送与 pref 写入 |
| G1 覆盖粘性 | Phase 0 | 保留持久化 + 危险指令页显示“当前覆盖” + 一键清除 |
| G6 / 3.4 / 3.5 | 大剂量收口 | V2 默认开启 → 真机双波/延展/取消/断连回归 → 删 legacy `BolusWindow` / `BolusNotifications` → 统一 registry |
| G4 / G5 | 查询收口 | 先删死配置、对齐 topic；命令清单下沉与 12 份首刷统一逐页做；不先接 budget |
| G2 | 大剂量、查询之后 | 当前只写 9 条同名 path 归属表 + 行为快照，不抽 Router；语义稳定后再机械搬 |
| G3 全量 writer | 大剂量、查询之后 | 当前冻结新增写点；legacy 删除后再迁 `PumpStateWriter` |
| G1.3 绕过面清单 | 安全收口 | 文档化即可，不新增发送层闸；Debug 页与 HTTP 写端点逐条标 `intentional / 已被挡 / 待接` |
| G1-补 口令闸 / W4.2 | 安全收口最后 | 入口一次校验、会话级、明文；`debug-write` 空实现删/补，`pump/messages`、`comm/messages` 补 unsafe 门 |
| W3.2 统一 loader | 安全收口之后 | `PumpCapabilities`/`BleLinkPolicy` 被 O1/O7 安全上限依赖，不能在安全真机验收前改解析层 |

### 11.5 与原稿的明确分歧

1. **W2 不整体前置**：G2 抽 Router 2–3 天且 Activity 侧零测试，先搬会与大剂量语义改动冲突；只做归属表和快照。
2. **G3 debug-only 断言不够**：release 装机路径不会触发；改成 CI grep + 评审白名单 + 运行期计数。
3. **G5 不在本期接 budget**：限流会改变查询时序，和 CGM 抓包/真机验收冲突；先删死配置。
4. **W3.2 后移**：四套 loader 中 `QueryPolicyLoader`/`NotificationPolicyLoader` 可先统一；`PumpCapabilities`/`BleLinkPolicy` 放安全收口后。
5. **工期**：原稿 10–12 个工作日偏乐观；含 G2/G4 回归按 2–3 周预期。

### 11.6 本轮已执行

- `9a849ad1`：G7 修复（`toContent` 传 `hasExtendedLeg`）+ `onPumpModel` 空型号保护；`PumppanBolusSnapshotTest` 9/9、全量 479/479、`mobile+wear assembleRelease` 通过。
- Phase 0 续做：危险指令页型号覆盖“当前覆盖”提示 + 一键清除；提交 `4bb1b4f2`，release 构建通过，真机 `4c49b224` 已验证清除后回到 AUTO。
- 已落文档：`docs/feature/双消息路径归属表-pumppan.md`、`docs/feature/绕过面清单-pumppan.md`。

## 12. 复核后的勘误（2026-11-21）

> 本节记录写回过程中对原稿事实的再核对结果；与上文冲突时以本节为准。

### 12.1 9 条同名 path 不是 9 条双处理

逐行核对 `MainActivity.kt` / `CommService.kt` 后：

- 6 条是 **Activity → Service 的发送/接收两端**：`BOLUS_CANCEL`、`BOLUS_REQUEST_PHONE`、`REQUEST_SERVICE_STATUS`、`SERVICE_STATUS_ACKNOWLEDGED`、`STOP_COMM`、`WRITE_CHARACTERISTIC_FAILED_CALLBACK`。
- 2 条是 **Service → Activity 发送、Activity 接收**：`COMM_STARTED`、`PUMP_FINDER_STARTED`。同名常量服务两个方向，不能合并成一个 handler。
- 1 条 `SET_PAIRING_CODE`：`PumpSetup` 广播，Activity 接收并应用配对码，**Service 分支是空接收**（只打日志，无副作用），是唯一可删的冗余。

所以 G2 的“9 条两边都处理”表述过重；抽 Router 的收益是结构清晰，不是修 bug。归属表已按实际方向落盘，抽 Router 时按表搬，不按常量名合并。

### 12.2 `debug-write-bt-characteristic` 是空实现

`HttpDebugApiService.kt:1526-1541` 的函数体只有：

- 构造一个未使用的 `buildRequestBlob` lambda；
- `// todo`；
- `return newFixedLengthResponse("")`。

没有解析请求、没有写 characteristic、没有调用任何发送回调。原稿修订三把它记作“刻意放开（上游锁、本地解）”与代码不符；应改记为 **空实现**。安全收口时二选一：删路由，或实现后接 `unsafeEndpointsBlocked()`。

### 12.3 HTTP 写端点的二次门覆盖

`unsafeEndpointsBlocked()` 实际只被两处调用：

- `POST /api/pump/raw-command`（`:1057`）
- `POST /api/pump/bolus-probe`（`:1159`）

`POST /api/pump/messages` 与 `POST /api/comm/messages` 只有 `httpDebugApiEnabled()` + Basic auth，没有 unsafe 二次门。前者可批量反序列化并发送 `Message`，后者可向消息总线注入任意 `path`（包括 `TO_SERVER_BOLUS_CANCEL`、`TO_PUMP_COMMAND`）。这两条标 `待接`，放入安全收口；`debug-write` 因是空实现，标 `空实现`，不按绕过面计。

### 12.4 对顺序的影响

不改变 §11 的总排序：G2 仍后移、绕过面只文档化、口令闸最后。唯一调整是安全收口的工作项从“给 debug-write 接门”改为“删/实现 debug-write + 给 pump/messages、comm/messages 补门”。


