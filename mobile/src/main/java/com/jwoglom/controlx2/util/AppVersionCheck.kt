package com.jwoglom.controlx2.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.google.common.base.Strings
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.notification.NotificationRegistry
import org.json.JSONObject
import timber.log.Timber
import java.util.*


const val AppVersionCheckUrl = "https://versioncheck.controlx2.org/check/"
const val AppOpenUrl = "https://github.com/jwoglom/controlx2/releases"

/**
 * On [CommService] launch, a scheduled task is set for the first background update which:
 *  1. Sends a network request to https://versioncheck.controlx2.org/check/ containing:
 *    - PumpX2 software version
 *    - Current timezone of the phone
 *    - Current region name in the locale
 *    - A device-generated UUID stored in SharedPreferences
 *  2. Parse the response, identifying whether there is an updated version available.
 *  3. If an updated version is available, sends a system notification which, when clicked,
 *     opens the GitHub releases page to download the update.
 *
 * Following this check, another check is not performed until the background update following
 * the next time the background service is started (when onCreate is next triggered).
 */
fun AppVersionCheck(context: Context) {
    val version = AppVersionInfo(context)
    val data = buildAppVersionCheckData(context, version)

    Timber.i("AppVersionCheck init: using server $AppVersionCheckUrl")
    Timber.i("AppVersionCheck data: $data")
    val req = JsonObjectRequest(
        Request.Method.POST,
        "${AppVersionCheckUrl}${version.version}",
        data,
        { response ->
            Timber.i("AppVersionCheck response: $response")
            val upToDate: Boolean? = response.getBoolean("upToDate")
            if (upToDate == false) {
                val newVersion = Strings.nullToEmpty(response.getString("newVersion"))
                val description = Strings.nullToEmpty(response.getString("description"))

                notifyForUpdate(context, description, newVersion)
            }
        },
        { error ->
            Timber.e(error, "AppVersionCheck error: $error")
        }
    )

    VolleyQueue.getInstance(context).add(req)
}

fun buildAppVersionCheckData(context: Context, version: AppVersionInfo): JSONObject {
    val o = JSONObject()
    o.put("version", version.toJsonObject())

    val u = JSONObject()
    u.put("timezone", TimeZone.getDefault().id)
    u.put("countryCode", Locale.getDefault().country)
    u.put("deviceUuid", getDeviceUuid(context))

    o.put("user", u)

    return o
}

/**
 * deviceUuid is a random UUID used to help approximate the total users of ControlX2
 * when checking for version updates, given that the same device may check-in multiple times.
 */
fun getDeviceUuid(context: Context): String {
    val prefs = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
    var uuid = prefs.getString("appInstanceUuid", "") ?: ""
    if (Strings.isNullOrEmpty(uuid)) {
        uuid = UUID.randomUUID().toString()
        prefs.edit().putString("appInstanceUuid", uuid).apply()
    }
    return uuid
}

fun notifyForUpdate(context: Context, description: String, newVersion: String) {
    // 更新提示属于 GENERAL：沿用既有通道（避免丢失用户的通道设置），
    // 但去掉 ticker / 高优先级，尽量不打断；通道本身若仍是 HIGH，系统可能仍抬升，
    // 彻底降级需要新通道，按 P3「不整体迁移通道」的约束本轮不做。
    val notificationChannelId = NotificationRegistry.APP_UPDATE_CHANNEL_ID

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
        notificationChannelId,
        context.getString(R.string.app_notice_channel_for_app_update),
        NotificationManager.IMPORTANCE_LOW
    ).let {
        it.description = context.getString(R.string.app_ctrl_x2_app_updates)
        it.setShowBadge(false)
        it.lockscreenVisibility = 1

        it
    }
    notificationManager.createNotificationChannel(channel)

    val notificationIntent = Intent(Intent.ACTION_VIEW, Uri.parse(AppOpenUrl))
    val pendingIntent = PendingIntent.getActivity(context, 0, notificationIntent,
        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)

    val notif = NotificationCompat.Builder(context, notificationChannelId)
        .setSmallIcon(R.drawable.pump)
        .setContentTitle(context.getString(R.string.app_ctrl_x2_update_available_new_version, newVersion))
        .setContentText(description)
        .setContentIntent(pendingIntent)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setAutoCancel(true)
        .build()

    notificationManager.notify(NotificationRegistry.APP_UPDATE_NOTIFICATION_ID, notif)
}