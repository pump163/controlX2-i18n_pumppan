package com.pumppan.controlx2

import android.app.Application
import android.content.Context
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
// DIAG-TEMP 已移除：临时断连监控包已删除；需要恢复时从 git 历史取回。
// import com.jwoglom.controlx2.shared.diag.DiagMonitor
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.notification.NotificationPlatform
import com.jwoglom.controlx2.shared.notification.NotificationPolicyLoader
import com.jwoglom.controlx2.shared.notification.NotificationPumpModel
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.PumpClock
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.pumpx2.pump.messages.Message
import com.pumppan.controlx2.bolus.send.BolusEvidenceLog
import com.pumppan.controlx2.bolus.state.PumpCapabilities
import com.pumppan.controlx2.ledger.BolusLedger
import com.pumppan.controlx2.notifications.LegacyNotificationChannels
import com.pumppan.controlx2.query.QueryPolicyLoader
import com.pumppan.controlx2.scheduled.ScheduledBolusSender
import com.pumppan.controlx2.scheduled.ScheduledBolusRuntime
import com.pumppan.controlx2.ui.NotificationText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * pumppan: 全局 Application，挂三件事。
 * 1. attachBaseContext 让 applicationContext 跟随语言开关；
 *    注意 Activity / CommService / MobileClientService 各自也在 attachBaseContext 里
 *    手动 wrap——Service 不会因语言切换而重建，已显示的通知文案要重启应用后才更新。
 * 2. onCreate 时把持久化的泵型号覆盖灌进全局开关。
 * 3. onCreate 时调 FeatureFlag.initState 读 SharedPreferences 初始化全局 mutableStateOf，
 *    保证 Dashboard 首次打开时全局状态 = 用户上次保存的值（而非默认 true）。
 */
class PumppanApplication : Application() {

    /** 定时链到点发送用的进程级作用域：闹钟唤醒进程时 Activity 可能还没创建。 */
    private val scheduledScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(PumppanLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        PumpClock.load(getSharedPreferences("WearX2", Context.MODE_PRIVATE))
        PumppanPumpModel.apply(this)
        PumpCapabilities.initialize(this)
        QueryPolicyLoader.initialize(this)
        NotificationText.initialize()
        NotificationPolicyLoader.initialize(
            this,
            NotificationPlatform.MOBILE,
            when (PumppanPrefs.pumpModel(this)) {
                PumppanPumpModel.MOBI -> NotificationPumpModel.MOBI
                PumppanPumpModel.SLIM_X2,
                PumppanPumpModel.AUTO,
                -> NotificationPumpModel.SLIMX2
            },
        )
        // 清掉已无活引用的旧通道，避免 MIUI 通知类别页出现同名重复项。
        LegacyNotificationChannels.deleteOnStartup(this)
        // 进程启动只做一次遗留链现场清理；Activity 重建/深链回到前台不得清空内存链。
        ScheduledBolusRuntime.resetAfterProcessDeath(this)
        BolusEvidenceLog.initialize(this)
        FeatureFlag.initState(this)
        // DiagMonitor.initialize(this) // DIAG-TEMP：断连临时监控，已删除

        // 定时大剂量：到点发送的唯一执行器。放在 Application 而不是 Composable，
        // 这样闹钟唤醒进程（Activity 未创建）时也能走同一套 preflight + -94/-98。
        val bus = MessageBusFactory.createMessageBus(this)
        val sendPumpCommands: (SendType, List<Message>) -> Unit = { type, msgs ->
            if (msgs.isNotEmpty()) {
                bus.sendMessage(
                    "${MessagePaths.PREFIX_TO_PUMP}${type.slug}",
                    PumpMessageSerializer.toBulkBytes(msgs),
                    MessageBusSender.MOBILE_UI,
                )
            }
        }
        // 宽限期结束撤销本笔；即使 pumpConnected 已变 false 也要把取消指令交出去，
        // 让重连后的服务端按 bolusId 处理，而不是把「已发出」的笔留在泵上。
        ScheduledBolusRuntime.installCancelAction { bolusId ->
            ScheduledBolusSender.cancelBolus(sendPumpCommands, bolusId)
        }
        ScheduledBolusRuntime.installSender(scheduledScope) { doseMilliunits ->
            if (dataStore.pumpConnected.value != true) {
                ScheduledBolusSender.SendResult.Failed(
                    com.jwoglom.controlx2.R.string.scheduled_preflight_link,
                    retryable = true,
                )
            } else {
                val sendMessage: (String, ByteArray) -> Unit = { path, bytes ->
                    bus.sendMessage(path, bytes, MessageBusSender.MOBILE_UI)
                }
                ScheduledBolusSender.preflightAndSend(
                    context = this,
                    dataStore = dataStore,
                    sendPumpCommands = sendPumpCommands,
                    sendMessage = sendMessage,
                    doseMilliunits = doseMilliunits,
                )
            }
        }
        // 流水开始证据是链锚点；进程级订阅，避免 Activity 重建时重复注册或丢回调。
        BolusLedger.addStartObserver { observation ->
            ScheduledBolusRuntime.onStartObservation(this, observation)
        }
    }
}
