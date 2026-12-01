package ai.finvo.dot.mobile.system

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import ai.finvo.dot.mobile.MainActivity
import ai.finvo.dot.mobile.R
import ai.finvo.dot.mobile.core.DotApiClient
import ai.finvo.dot.mobile.core.DotChatMarkdownParser
import ai.finvo.dot.mobile.core.DotLocalStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Optional low-power SSE guard service for domestic ROMs without GMS/FCM.
 * Zero WakeLock; cleanly exits on stop or missing connection.
 */
class DotLiveGuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        DotNotificationHelper.ensureChannels(this)
        val openAppIntent = PendingIntent.getActivity(
            this,
            91,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, DotNotificationHelper.CHANNEL_GUARD)
            .setSmallIcon(R.drawable.ic_stat_dot)
            .setContentTitle("DSH Dot 轻守护")
            .setContentText("正在接收电脑工作台的参谋新报与拍板轻提醒")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .build()

        val startedOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!startedOk) {
            stopSelf()
            return START_NOT_STICKY
        }
        isGuardRunning = true
        startEventLoop()
        return START_NOT_STICKY
    }

    private fun startEventLoop() {
        if (watchJob?.isActive == true) return
        val storage = DotLocalStorage(applicationContext)
        val api = DotApiClient()
        watchJob = scope.launch {
            while (isActive) {
                val conn = storage.loadConnection()
                if (conn == null || !storage.liveGuardEnabled) {
                    stopSelf()
                    return@launch
                }
                val resolved = api.resolveReachableEndpoint(conn)
                if (resolved != null) {
                    storage.saveConnection(resolved.healedConnection)
                    api.subscribeEvents(
                        baseUrl = resolved.baseUrl,
                        token = resolved.healedConnection.token,
                        onSnapshot = { snap ->
                            storage.saveSnapshot(snap)
                            DotTodayAppWidgetProvider.updateAllWidgets(applicationContext)
                            val unread = snap.messages.lastOrNull {
                                it.role == "assistant" && it.proactive == true && it.unread == true
                            }
                            if (unread != null && unread.id != storage.lastNotifiedProactiveId) {
                                storage.lastNotifiedProactiveId = unread.id
                                DotNotificationHelper.postProactiveAlert(
                                    context = applicationContext,
                                    title = unread.proactiveTitle?.takeIf { it.isNotBlank() } ?: "参谋新报",
                                    body = DotChatMarkdownParser.proactiveCardPreview(unread.text, 2),
                                    messageId = unread.id
                                )
                            }
                        },
                        onError = { /* backoff before retry */ }
                    )
                }
                delay(15_000L)
            }
        }
    }

    override fun onDestroy() {
        isGuardRunning = false
        watchJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ai.finvo.dot.mobile.action.START_GUARD"
        const val ACTION_STOP = "ai.finvo.dot.mobile.action.STOP_GUARD"
        private const val NOTIFICATION_ID = 58471

        @Volatile
        private var isGuardRunning: Boolean = false

        fun syncState(context: Context, enabled: Boolean) {
            val intent = Intent(context, DotLiveGuardService::class.java).apply {
                action = if (enabled) ACTION_START else ACTION_STOP
            }
            runCatching {
                if (enabled) {
                    context.startForegroundService(intent)
                } else {
                    context.stopService(intent)
                }
            }
        }

        fun notifyStandaloneProgress(
            context: Context,
            stepLabel: String,
            completedSteps: Int,
            totalSteps: Int
        ) {
            runCatching {
                val cleanLabel = stepLabel.trim().ifEmpty { "正在本机分步处理" }
                val progressText = if (totalSteps > 1) {
                    "$cleanLabel（第 ${completedSteps.coerceAtMost(totalSteps)}/$totalSteps 步）"
                } else {
                    cleanLabel
                }
                if (isGuardRunning) {
                    updateRunningGuardNotification(context, "DSH Dot · 本机推进中", progressText)
                } else {
                    DotNotificationHelper.postStandaloneProgress(
                        context = context,
                        title = "DSH Dot · 本机推进中",
                        detail = progressText,
                        completedSteps = completedSteps,
                        totalSteps = totalSteps,
                        isComplete = false
                    )
                }
            }
        }

        fun notifyStandaloneComplete(context: Context, summary: String) {
            runCatching {
                val receipt = summary.trim().ifEmpty { "本机多步处理已完成" }.take(96)
                if (isGuardRunning) {
                    updateRunningGuardNotification(context, "DSH Dot 轻守护", "已完成：$receipt")
                } else {
                    DotNotificationHelper.postStandaloneProgress(
                        context = context,
                        title = "DSH Dot · 已完成本机办理",
                        detail = receipt,
                        isComplete = true
                    )
                }
            }
        }

        private fun updateRunningGuardNotification(context: Context, title: String, contentText: String) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            DotNotificationHelper.ensureChannels(context)
            val openAppIntent = PendingIntent.getActivity(
                context,
                91,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, DotNotificationHelper.CHANNEL_GUARD)
                .setSmallIcon(R.drawable.ic_stat_dot)
                .setContentTitle(title)
                .setContentText(contentText)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(openAppIntent)
                .build()
            nm.notify(NOTIFICATION_ID, notification)
        }
    }
}
