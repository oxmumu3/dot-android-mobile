package ai.finvo.dot.mobile.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import ai.finvo.dot.mobile.MainActivity
import ai.finvo.dot.mobile.R
import ai.finvo.dot.mobile.core.DotChatMarkdownParser
import ai.finvo.dot.mobile.core.DotLocalStorage

class DotTodayAppWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, DotTodayAppWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val storage = DotLocalStorage(context)
            val snap = storage.loadSnapshot()
            val unreadProactive = snap?.messages?.filter {
                it.role == "assistant" && it.proactive == true && it.unread == true
            }.orEmpty()
            val activeDossiers = snap?.dossiers?.filter { !it.isArchivedSession }.orEmpty()
            val pendingCount = snap?.reminders?.count { !it.done } ?: 0

            val eyebrow = if (unreadProactive.isNotEmpty()) {
                "参谋新报 · ${unreadProactive.size} 条待看"
            } else {
                "DSH Dot · ${snap?.deviceName ?: "随身记事"}"
            }
            val title = unreadProactive.lastOrNull()?.proactiveTitle?.takeIf { it.isNotBlank() }
                ?: activeDossiers.firstOrNull()?.title
                ?: "今日清净"
            val summary = unreadProactive.lastOrNull()?.let {
                DotChatMarkdownParser.proactiveCardPreview(it.text, maxLines = 2)
            } ?: activeDossiers.firstOrNull()?.let {
                it.whyHere?.takeIf { s -> s.isNotBlank() } ?: it.summary
            } ?: "点击打开主对话或查看日程"
            val counts = if (pendingCount > 0) "$pendingCount 随手办" else "${activeDossiers.size} 在办"

            val views = RemoteViews(context.packageName, R.layout.widget_dot_today).apply {
                setTextViewText(R.id.widget_eyebrow, eyebrow)
                setTextViewText(R.id.widget_title, title)
                setTextViewText(R.id.widget_summary, summary)
                setTextViewText(R.id.widget_counts, counts)
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse(if (unreadProactive.isNotEmpty()) "dotmobile://chat" else "dotmobile://today")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pi = PendingIntent.getActivity(
                    context,
                    widgetId,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.widget_root, pi)
            }
            manager.updateAppWidget(widgetId, views)
        }
    }
}
