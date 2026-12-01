package ai.finvo.dot.mobile.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ai.finvo.dot.mobile.MainActivity
import ai.finvo.dot.mobile.R

object DotNotificationHelper {
    const val CHANNEL_PROACTIVE = "dot_proactive"
    const val CHANNEL_GUARD = "dot_guard"
    private const val STANDALONE_PROGRESS_ID = 58472

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val proactive = NotificationChannel(
            CHANNEL_PROACTIVE,
            "参谋新报与拍板提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "有新参谋新报或待你拍板事项时轻推提醒"
        }
        val guard = NotificationChannel(
            CHANNEL_GUARD,
            "后台轻守护",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "无 GMS 环境下保持桌面工作台消息实时直达"
            setShowBadge(false)
        }
        manager.createNotificationChannel(proactive)
        manager.createNotificationChannel(guard)
    }

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun postProactiveAlert(
        context: Context,
        title: String,
        body: String,
        messageId: String? = null
    ) {
        if (!hasPermission(context)) return
        ensureChannels(context)
        val deepLink = if (!messageId.isNullOrBlank()) {
            "dotmobile://chat?messageId=${Uri.encode(messageId)}"
        } else {
            "dotmobile://chat"
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(deepLink)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            (messageId ?: title).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_PROACTIVE)
            .setSmallIcon(R.drawable.ic_stat_dot)
            .setContentTitle(title.ifBlank { "DSH Dot · 参谋新报" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(context).notify((messageId ?: title).hashCode(), notif)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }

    fun postStandaloneProgress(
        context: Context,
        title: String,
        detail: String,
        completedSteps: Int = 0,
        totalSteps: Int = 0,
        isComplete: Boolean = false
    ) {
        runCatching {
            if (!hasPermission(context)) return
            ensureChannels(context)
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("dotmobile://chat")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                STANDALONE_PROGRESS_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_GUARD)
                .setSmallIcon(R.drawable.ic_stat_dot)
                .setContentTitle(title.ifBlank { "DSH Dot · 本机处理" })
                .setContentText(detail)
                .setSilent(true)
                .setOngoing(!isComplete)
                .setAutoCancel(isComplete)
                .setContentIntent(pi)
            if (!isComplete && totalSteps > 0) {
                builder.setProgress(totalSteps, completedSteps.coerceIn(0, totalSteps), false)
            } else {
                builder.setProgress(0, 0, false)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            NotificationManagerCompat.from(context).notify(STANDALONE_PROGRESS_ID, builder.build())
        }
    }

    fun clearStandaloneProgress(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(STANDALONE_PROGRESS_ID)
        }
    }
}
