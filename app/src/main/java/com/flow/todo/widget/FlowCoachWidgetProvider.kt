package com.flow.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.flow.todo.MainActivity
import com.flow.todo.R
import com.flow.todo.coach.data.CoachController
import com.flow.todo.coach.work.CoachScheduler

/**
 * Native RemoteViews AI Coach home-screen / lock-screen widget.
 * Shows the latest message from the user's chosen persona with a 1-tap refresh action.
 */
class FlowCoachWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        render(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        render(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_COACH_REFRESH -> {
                CoachScheduler.enqueueManual(context)
                requestUpdate(context)
            }

            Intent.ACTION_CONFIGURATION_CHANGED,
            Intent.ACTION_WALLPAPER_CHANGED -> requestUpdate(context)
        }
    }

    companion object {
        const val ACTION_COACH_REFRESH = "com.flow.todo.ACTION_COACH_REFRESH"
        const val ACTION_OPEN_COACH = "com.flow.todo.ACTION_OPEN_COACH"

        fun requestUpdate(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, FlowCoachWidgetProvider::class.java))
                if (ids.isNotEmpty()) render(context, mgr, ids)
            }
        }

        private fun render(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val controller = CoachController.get(context)
            val settings = controller.settings.value
            val configured = settings.enabled && settings.provider in controller.configuredProviders.value
            val message = controller.latest.value
            val status = controller.status.value
            val nowMillis = System.currentTimeMillis()

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_COACH
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val openPending = PendingIntent.getActivity(
                context,
                301,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val refreshPending = if (configured) {
                PendingIntent.getBroadcast(
                    context,
                    302,
                    Intent(context, FlowCoachWidgetProvider::class.java).setAction(ACTION_COACH_REFRESH),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                openPending
            }

            val headerText = when {
                !configured -> "AI COACH"
                message != null -> "${message.personaEmoji} ${message.personaName.uppercase()} · ${message.tone.label.uppercase()}"
                else -> "AI COACH"
            }

            val bodyText = when {
                !configured -> "Meet your AI coach. Tap to add your API key and pick a personality."
                status.isGenerating -> "Thinking…"
                message != null -> message.text
                !status.error.isNullOrBlank() -> status.error
                else -> "Tap refresh for your first message."
            }

            for (id in ids) {
                val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
                val heightDp = (opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                    ?.takeIf { it > 0 }
                    ?: opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                        ?.takeIf { it > 0 }
                    ?: 120)

                val showFooter = heightDp >= 110 && configured && message != null && !status.isGenerating
                val maxLines = ((heightDp - if (showFooter) 76 else 56) / 19).coerceIn(1, 10)

                val views = RemoteViews(context.packageName, R.layout.widget_coach)
                views.setTextViewText(R.id.coach_header_text, headerText)
                views.setTextViewText(R.id.coach_body, bodyText)
                views.setInt(R.id.coach_body, "setMaxLines", maxLines)

                if (showFooter && message != null) {
                    val topics = if (message.topicLabels.isEmpty()) "" else " · ${message.topicLabels.joinToString(", ")}"
                    views.setViewVisibility(R.id.coach_footer, View.VISIBLE)
                    views.setTextViewText(R.id.coach_footer, timeAgo(nowMillis - message.timeMillis) + topics)
                } else {
                    views.setViewVisibility(R.id.coach_footer, View.GONE)
                }

                views.setOnClickPendingIntent(R.id.coach_widget_root, openPending)
                views.setOnClickPendingIntent(R.id.coach_header_text, openPending)
                views.setOnClickPendingIntent(R.id.coach_body, openPending)
                views.setOnClickPendingIntent(R.id.coach_footer, openPending)
                views.setOnClickPendingIntent(R.id.coach_btn_refresh, refreshPending)

                mgr.updateAppWidget(id, views)
            }
        }

        private fun timeAgo(deltaMillis: Long): String {
            val m = (deltaMillis / 60_000L).coerceAtLeast(0)
            return when {
                m < 1 -> "just now"
                m < 60 -> "${m}m ago"
                m < 24 * 60 -> "${m / 60}h ago"
                else -> "${m / (24 * 60)}d ago"
            }
        }
    }
}
