package ai.finvo.dot.mobile.system

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ai.finvo.dot.mobile.core.DotApiClient
import ai.finvo.dot.mobile.core.DotChatMarkdownParser
import ai.finvo.dot.mobile.core.DotLocalStorage
import java.util.concurrent.TimeUnit

class DotProactiveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val storage = DotLocalStorage(applicationContext)
        val conn = storage.loadConnection() ?: return Result.success()
        val api = DotApiClient()
        val resolved = api.resolveReachableEndpoint(conn) ?: return Result.retry()
        storage.saveConnection(resolved.healedConnection)
        val boot = runCatching {
            api.fetchBootstrap(resolved.baseUrl, resolved.healedConnection.token)
        }.getOrNull() ?: return Result.retry()
        val snap = boot.snapshot ?: return Result.success()
        storage.saveSnapshot(snap)
        DotTodayAppWidgetProvider.updateAllWidgets(applicationContext)

        val latestUnread = snap.messages.lastOrNull { it.role == "assistant" && it.proactive == true && it.unread == true }
        if (latestUnread != null && latestUnread.id != storage.lastNotifiedProactiveId) {
            storage.lastNotifiedProactiveId = latestUnread.id
            val cleanBody = DotChatMarkdownParser.proactiveCardPreview(latestUnread.text, maxLines = 2)
                .ifBlank { "有新的参谋跟进结果待查看" }
            DotNotificationHelper.postProactiveAlert(
                context = applicationContext,
                title = latestUnread.proactiveTitle?.takeIf { it.isNotBlank() } ?: "参谋新报",
                body = cleanBody,
                messageId = latestUnread.id
            )
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "dot_proactive_periodic_sync"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<DotProactiveWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
