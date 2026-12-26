package com.v2ray.ang.handler

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AwgTunnelProfile
import com.v2ray.ang.ui.awg.AwgListActivity

/**
 * Notification for the standalone WireGuard / AmneziaWG tunnel backend.
 * This is intentionally independent from the Xray foreground notification because
 * AWG is not owned by CoreVpnService/CoreServiceManager.
 */
object AwgNotificationManager {
    private const val CHANNEL_ID = "awg_vpn"
    private const val CHANNEL_NAME = "WireGuard / AmneziaWG"
    private const val NOTIFICATION_ID = 1002
    private const val NOTIFICATION_PENDING_INTENT_CONTENT = 10021
    private const val NOTIFICATION_PENDING_INTENT_STOP = 10022
    private const val NOTIFICATION_PENDING_INTENT_RESTART = 10023

    fun show(context: Context, profile: AwgTunnelProfile) {
        val appContext = context.applicationContext
        createChannel(appContext)

        val openIntent = Intent(appContext, AwgListActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val contentIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_PENDING_INTENT_CONTENT,
            openIntent,
            flags
        )

        val stopIntent = Intent(AppConfig.BROADCAST_ACTION_AWG_SERVICE).apply {
            `package` = AppConfig.ANG_PACKAGE
            putExtra("key", AppConfig.MSG_AWG_STOP)
            putExtra("guid", profile.guid)
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            appContext,
            NOTIFICATION_PENDING_INTENT_STOP,
            stopIntent,
            flags
        )

        val restartIntent = Intent(AppConfig.BROADCAST_ACTION_AWG_SERVICE).apply {
            `package` = AppConfig.ANG_PACKAGE
            putExtra("key", AppConfig.MSG_AWG_RESTART)
            putExtra("guid", profile.guid)
        }
        val restartPendingIntent = PendingIntent.getBroadcast(
            appContext,
            NOTIFICATION_PENDING_INTENT_RESTART,
            restartIntent,
            flags
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle("WireGuard / AmneziaWG")
            .setContentText(profile.name.ifBlank { "Connected" })
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_delete_24dp, "Stop", stopPendingIntent)
            .addAction(R.drawable.ic_restore_24dp, "Restart", restartPendingIntent)
            .build()

        appContext.getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        context.applicationContext
            .getSystemService(NotificationManager::class.java)
            ?.cancel(NOTIFICATION_ID)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        )
    }
}
