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
import androidx.core.content.ContextCompat
import com.flow.todo.MainActivity
import com.flow.todo.R
import com.flow.todo.data.local.FlowDatabase
import com.flow.todo.data.local.TaskEntity
import com.flow.todo.system.FlowQuickSettingsTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Native RemoteViews Tasks home-screen widget.
 * Adapts to widget height (compact 1-row, medium 2-3 rows, tall up to 5 rows + overflow footer),
 * uses Material You / day-night color resources, and supports 1-tap task check-off and Quick Capture.
 */
class FlowGlassWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        scope.launch {
            try {
                refreshWidgets(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = goAsync()
        scope.launch {
            try {
                refreshWidgets(context.applicationContext, appWidgetManager, intArrayOf(appWidgetId))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_CONFIGURATION_CHANGED,
            Intent.ACTION_WALLPAPER_CHANGED -> requestWidgetUpdate(context)

            ACTION_COMPLETE_TOP_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (taskId.isNullOrBlank()) {
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        action = ACTION_OPEN_TODAY
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    runCatching { context.startActivity(openIntent) }
                    return
                }

                val pending = goAsync()
                scope.launch {
                    try {
                        val app = context.applicationContext
                        val dao = FlowDatabase.getInstance(app).flowDao()
                        val target = dao.getTaskById(taskId)
                        if (target != null && !target.isCompleted && target.recurrenceRuleRaw.isNullOrBlank()) {
                            dao.upsertTask(
                                target.copy(
                                    isCompleted = true,
                                    completedAt = System.currentTimeMillis()
                                )
                            )
                        }
                        val mgr = AppWidgetManager.getInstance(app)
                        refreshWidgets(app, mgr, widgetIds(app))
                        FlowCalendarWidgetProvider.requestUpdate(app)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_QUICK_CAPTURE = "com.flow.todo.ACTION_QUICK_CAPTURE"
        const val ACTION_VOICE_CAPTURE = "com.flow.todo.ACTION_VOICE_CAPTURE"
        const val ACTION_OPEN_TODAY = "com.flow.todo.ACTION_OPEN_TODAY"
        const val ACTION_COMPLETE_TOP_TASK = "com.flow.todo.ACTION_WIDGET_COMPLETE_TOP_TASK"

        const val WIDGET_CACHE_PREFS = "flow_widget_cache_prefs"
        const val KEY_COMPLETED_TODAY = "completed_today"
        const val KEY_OPEN_TODAY = "open_today"
        const val KEY_TOTAL_TODAY = "total_today"

        private const val EXTRA_TASK_ID = "extra_task_id"
        private const val MAX_ROWS = 5

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val ROW_IDS = intArrayOf(
            R.id.task_row_0, R.id.task_row_1, R.id.task_row_2, R.id.task_row_3, R.id.task_row_4
        )
        private val CHECK_IDS = intArrayOf(
            R.id.task_check_0, R.id.task_check_1, R.id.task_check_2, R.id.task_check_3, R.id.task_check_4
        )
        private val TITLE_IDS = intArrayOf(
            R.id.task_title_0, R.id.task_title_1, R.id.task_title_2, R.id.task_title_3, R.id.task_title_4
        )
        private val BADGE_IDS = intArrayOf(
            R.id.task_badge_0, R.id.task_badge_1, R.id.task_badge_2, R.id.task_badge_3, R.id.task_badge_4
        )

        /**
         * Loads tasks asynchronously from Room, refreshes all Tasks widgets,
         * caches today's counts for the Quick Settings tile, and requests a tile refresh.
         */
        fun requestWidgetUpdate(context: Context) {
            val app = context.applicationContext
            scope.launch {
                runCatching {
                    val mgr = AppWidgetManager.getInstance(app)
                    refreshWidgets(app, mgr, widgetIds(app))
                }
            }
        }

        private fun widgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, FlowGlassWidgetProvider::class.java))

        private suspend fun refreshWidgets(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray
        ) {
            val tasks = FlowDatabase.getInstance(context).flowDao().getAllTasks()
            val today = LocalDate.now()
            val todayEpoch = today.toEpochDay()
            val dayStartMillis = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val openTasks = tasks
                .filter { !it.isCompleted }
                .sortedWith(taskComparator(todayEpoch))
            val completedToday = tasks.count { it.isCompleted && (it.completedAt ?: 0L) >= dayStartMillis }
            val openCount = openTasks.size
            val totalToday = completedToday + openCount

            context.getSharedPreferences(WIDGET_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_COMPLETED_TODAY, completedToday)
                .putInt(KEY_OPEN_TODAY, openCount)
                .putInt(KEY_TOTAL_TODAY, totalToday)
                .apply()

            FlowQuickSettingsTileService.requestTileUpdate(context)

            if (ids.isEmpty()) return

            val openTodayPending = activityIntent(context, ACTION_OPEN_TODAY, 201)
            val quickCapturePending = activityIntent(context, ACTION_QUICK_CAPTURE, 202)
            val colorPrimary = ContextCompat.getColor(context, R.color.widget_text_primary)
            val colorSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary)
            val colorAccent = ContextCompat.getColor(context, R.color.widget_accent)
            val colorOverdue = ContextCompat.getColor(context, R.color.widget_overdue)

            for (id in ids) {
                val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
                val heightDp = (opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                    ?.takeIf { it > 0 }
                    ?: opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                        ?.takeIf { it > 0 }
                    ?: 140)

                val views = RemoteViews(context.packageName, R.layout.widget_flow_glass)
                views.setOnClickPendingIntent(R.id.task_widget_root, openTodayPending)

                if (heightDp < 105) {
                    // Ultra-compact single-line mode
                    views.setViewVisibility(R.id.task_compact_row, View.VISIBLE)
                    views.setViewVisibility(R.id.task_header, View.GONE)
                    views.setViewVisibility(R.id.task_empty, View.GONE)
                    views.setViewVisibility(R.id.task_footer, View.GONE)
                    for (i in 0 until MAX_ROWS) views.setViewVisibility(ROW_IDS[i], View.GONE)

                    views.setOnClickPendingIntent(R.id.task_compact_row, openTodayPending)
                    views.setOnClickPendingIntent(R.id.task_compact_add, quickCapturePending)

                    val topTask = openTasks.firstOrNull()
                    if (topTask != null) {
                        val isOverdue = topTask.dueDateEpochDay != null && topTask.dueDateEpochDay < todayEpoch
                        val isRecurring = !topTask.recurrenceRuleRaw.isNullOrBlank()
                        views.setViewVisibility(R.id.task_compact_check, View.VISIBLE)
                        views.setImageViewResource(
                            R.id.task_compact_check,
                            when {
                                isRecurring -> R.drawable.ic_widget_dot
                                isOverdue -> R.drawable.ic_widget_check_overdue
                                else -> R.drawable.ic_widget_check_unchecked
                            }
                        )
                        views.setOnClickPendingIntent(
                            R.id.task_compact_check,
                            if (isRecurring) openTodayPending else completeTaskIntent(context, topTask.id, 219)
                        )
                        views.setTextViewText(R.id.task_compact_title, topTask.title.ifBlank { "(Untitled)" })
                        views.setTextColor(R.id.task_compact_title, colorPrimary)
                    } else {
                        views.setViewVisibility(R.id.task_compact_check, View.GONE)
                        views.setTextViewText(R.id.task_compact_title, "All clear")
                        views.setTextColor(R.id.task_compact_title, colorSecondary)
                    }
                } else {
                    // Medium or Tall mode
                    views.setViewVisibility(R.id.task_compact_row, View.GONE)
                    views.setViewVisibility(R.id.task_header, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.task_header_left, openTodayPending)
                    views.setOnClickPendingIntent(R.id.task_btn_add, quickCapturePending)

                    views.setTextViewText(
                        R.id.task_count_pill,
                        if (openCount == 0) "All clear" else "$openCount left"
                    )

                    val maxVisibleRows = when {
                        heightDp < 140 -> 2
                        heightDp <= 175 -> 3
                        else -> ((heightDp - 72) / 34).coerceIn(3, MAX_ROWS)
                    }

                    if (openTasks.isEmpty()) {
                        for (i in 0 until MAX_ROWS) views.setViewVisibility(ROW_IDS[i], View.GONE)
                        views.setViewVisibility(R.id.task_empty, View.VISIBLE)
                        views.setOnClickPendingIntent(R.id.task_empty, quickCapturePending)
                        views.setViewVisibility(R.id.task_footer, View.GONE)
                    } else {
                        views.setViewVisibility(R.id.task_empty, View.GONE)
                        val shownCount = minOf(openTasks.size, maxVisibleRows)
                        for (i in 0 until MAX_ROWS) {
                            if (i < shownCount) {
                                val task = openTasks[i]
                                val due = task.dueDateEpochDay
                                val isOverdue = due != null && due < todayEpoch
                                val isRecurring = !task.recurrenceRuleRaw.isNullOrBlank()

                                views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                                views.setOnClickPendingIntent(ROW_IDS[i], openTodayPending)
                                views.setImageViewResource(
                                    CHECK_IDS[i],
                                    when {
                                        isRecurring -> R.drawable.ic_widget_dot
                                        isOverdue -> R.drawable.ic_widget_check_overdue
                                        else -> R.drawable.ic_widget_check_unchecked
                                    }
                                )
                                views.setOnClickPendingIntent(
                                    CHECK_IDS[i],
                                    if (isRecurring) openTodayPending else completeTaskIntent(context, task.id, 220 + i)
                                )
                                views.setTextViewText(TITLE_IDS[i], task.title.ifBlank { "(Untitled)" })

                                val badge = when {
                                    isOverdue -> "Overdue" to colorOverdue
                                    due == todayEpoch -> "Today" to colorAccent
                                    due == todayEpoch + 1 -> "Tomorrow" to colorSecondary
                                    task.isFlagged -> "★" to colorAccent
                                    else -> null
                                }
                                if (badge != null) {
                                    views.setViewVisibility(BADGE_IDS[i], View.VISIBLE)
                                    views.setTextViewText(BADGE_IDS[i], badge.first)
                                    views.setTextColor(BADGE_IDS[i], badge.second)
                                } else {
                                    views.setViewVisibility(BADGE_IDS[i], View.GONE)
                                }
                            } else {
                                views.setViewVisibility(ROW_IDS[i], View.GONE)
                            }
                        }

                        val remaining = openTasks.size - shownCount
                        if (remaining > 0 && heightDp > 175) {
                            views.setViewVisibility(R.id.task_footer, View.VISIBLE)
                            views.setTextViewText(R.id.task_footer, "+$remaining more")
                            views.setOnClickPendingIntent(R.id.task_footer, openTodayPending)
                        } else {
                            views.setViewVisibility(R.id.task_footer, View.GONE)
                        }
                    }
                }

                mgr.updateAppWidget(id, views)
            }
        }

        private fun taskComparator(todayEpoch: Long): Comparator<TaskEntity> =
            compareBy<TaskEntity>(
                {
                    val due = it.dueDateEpochDay
                    when {
                        due != null && due < todayEpoch -> 0 // Overdue
                        due == todayEpoch -> 1 // Due today
                        it.isFlagged -> 2 // Flagged
                        due != null -> 3 // Upcoming
                        else -> 4 // Backlog
                    }
                },
                { it.dueDateEpochDay ?: Long.MAX_VALUE },
                { if (it.isFlagged) 0 else 1 },
                { -it.createdAt }
            )

        private fun activityIntent(context: Context, action: String, requestCode: Int): PendingIntent =
            PendingIntent.getActivity(
                context,
                requestCode,
                Intent(context, MainActivity::class.java).apply {
                    this.action = action
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        private fun completeTaskIntent(
            context: Context,
            taskId: String,
            requestCode: Int
        ): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, FlowGlassWidgetProvider::class.java).apply {
                    action = ACTION_COMPLETE_TOP_TASK
                    putExtra(EXTRA_TASK_ID, taskId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
