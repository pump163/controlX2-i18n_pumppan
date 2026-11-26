package com.jwoglom.controlx2.db.historylog

import android.util.LruCache
import androidx.room.Entity
import androidx.room.Ignore
import com.jwoglom.controlx2.shared.util.PumpClock
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import java.time.LocalDateTime

val itemLruCache = LruCache<Pair<Long, Int>, HistoryLog>(500)

const val HistoryLogTable = "pumpdata_historylog"

@Entity(
    tableName = HistoryLogTable,
    primaryKeys = ["seqId", "pumpSid"]
)
class HistoryLogItem(
    val seqId: Long,
    // pumpSid is the short pump serial: the final 3 digits of the serial number from the BT device name
    val pumpSid: Int = 0,
    val typeId: Int,
    val cargo: ByteArray,
    // Raw pump clock: local wall-clock seconds since 2008-01-01 00:00:00 as reported by the pump.
    val pumpTimeSec: Long = 0,
    @Deprecated("Replaced with pumpTimeSec. This field has ambiguous timezone encoding.")
    val pumpTime: LocalDateTime,
    val addedTime: LocalDateTime = LocalDateTime.now()
) {

    constructor(message: HistoryLog, addedTime: LocalDateTime = LocalDateTime.now()) : this(
        seqId=message.sequenceNum,
        pumpSid=0,
        typeId=message.typeId(),
        cargo=message.cargo,
        pumpTimeSec=message.pumpTimeSec,
        pumpTime=PumpClock.pumpTimeSecToPhoneLocal(message.pumpTimeSec),
        addedTime=addedTime
    )

    /**
     * Derive phone-local wall-clock time from [pumpTimeSec].
     *
     * [pumpTimeSec] is the pump's own clock; [PumpClock] applies the measured drift so
     * the UI/Nightscout follow the phone clock instead of the drifting pump clock.
     * Use this instead of the deprecated [pumpTime] field.
     */
    @Ignore
    fun pumpTimeLocal(): LocalDateTime = PumpClock.pumpTimeSecToPhoneLocal(pumpTimeSec)

    /**
     * CGM reading timestamp, in pump-clock seconds for [PumpClock].
     *
     * G7 backfill records carry two times: `pumpTimeSec` is when the record was written,
     * while `egvTimestamp` is when the glucose reading actually happened. The pump can
     * write a backfill batch with pumpTimeSec later than egvTimestamp (capture 2026-11-26:
     * 300s/600s late). G6/FSL records have no separate EGV timestamp, so fall back to
     * pumpTimeSec. Do not change [pumpTimeLocal] globally: non-CGM events still use pump time.
     */
    @Ignore
    fun cgmTimestampSeconds(): Long {
        if (typeId != 399) return pumpTimeSec
        return try {
            val egv = (parse() as? DexcomG7CGMHistoryLog)?.egvTimestamp ?: 0L
            if (egv > 0L) egv else pumpTimeSec
        } catch (_: Exception) {
            pumpTimeSec
        }
    }

    /** Phone-local time for a CGM reading; see [cgmTimestampSeconds]. */
    @Ignore
    fun cgmTimeLocal(): LocalDateTime = PumpClock.pumpTimeSecToPhoneLocal(cgmTimestampSeconds())

    @Ignore
    fun parse(): HistoryLog {
        itemLruCache[Pair(seqId, pumpSid)]?.let {
            return it
        }
        val cachedObj = try {
            val historyLogClass = HistoryLogParser.LOG_MESSAGE_IDS[typeId]
            if (historyLogClass != null) {
                val historyLog = historyLogClass.getDeclaredConstructor().newInstance()
                historyLog.parse(cargo)
                historyLog
            } else {
                HistoryLogParser.parse(cargo)
            }
        } catch (_: Exception) {
            HistoryLogParser.parse(cargo)
        }
        itemLruCache.put(Pair(seqId, pumpSid), cachedObj)
        return cachedObj
    }
}
