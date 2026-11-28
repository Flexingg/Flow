package com.flow.todo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.flow.todo.MainActivity
import com.flow.todo.R
import com.flow.todo.data.local.FlowDatabase
import com.flow.todo.widget.agenda.Agenda
import com.flow.todo.widget.agenda.AgendaEventInput
import com.flow.todo.widget.agenda.AgendaKind
import com.flow.todo.widget.agenda.AgendaTaskInput
import com.flow.todo.widget.agenda.CalendarAgenda
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Native RemoteViews Calendar agenda widget: displays today's events and due/overdue tasks
 * with 1-tap home-screen check-off, active "Now" highlight, and Quick Capture.
 */
class FlowCalendarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        scope.launch {
            try {
                renderAll(context.applicationContext, appWidgetManager, appWidgetIds)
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
                renderAll(context.applicationContext, appWidgetManager, intArrayOf(appWidgetId))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE -> {
                val id = intent.getStringExtra(EXTRA_ID) ?: return
                val kind = intent.getStringExtra(EXTRA_KIND) ?: return
                val pending = goAsync()
                scope.launch {
                    try {
                        val app = context.applicationContext
                        toggle(app, kind, id)
                        renderAll(app, AppWidgetManager.getInstance(app), widgetIds(app))
                        FlowGlassWidgetProvider.requestWidgetUpdate(app)
                    } finally {
                        pending.finish()
                    }
                }
            }

            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_CONFIGURATION_CHANGED -> requestUpdate(context)
        }
    }

    private suspend fun toggle(context: Context, kind: String, id: String) {
        val dao = FlowDatabase.getInstance(context).flowDao()
        val now = System.currentTimeMillis()
        if (kind == AgendaKind.EVENT.name) {
            val event = dao.getCalendarEventById(id) ?: return
            val done = !event.isCompleted
            dao.updateCalendarEventCompletion(id, done, if (done) now else null)
        } else {
            val task = dao.getTaskById(id) ?: return
            if (!task.recurrenceRuleRaw.isNullOrBlank()) return
            val done = !task.isCompleted
            dao.upsertTask(task.copy(isCompleted = done, completedAt = if (done) now else null))
        }
    }

    companion object {
        const val ACTION_OPEN_CALENDAR = "com.flow.todo.ACTION_OPEN_CALENDAR"
        private const val ACTION_TOGGLE = "com.flow.todo.ACTION_CALENDAR_WIDGET_TOGGLE"
        private const val EXTRA_ID = "extra_item_id"
        private const val EXTRA_KIND = "extra_item_kind"
        private const val MAX_ROWS = 6

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val ROW_IDS = intArrayOf(
            R.id.cal_row_0, R.id.cal_row_1, R.id.cal_row_2,
            R.id.cal_row_3, R.id.cal_row_4, R.id.cal_row_5
        )
        private val BAR_IDS = intArrayOf(
            R.id.cal_bar_0, R.id.cal_bar_1, R.id.cal_bar_2,
            R.id.cal_bar_3, R.id.cal_bar_4, R.id.cal_bar_5
        )
        private val TIME_IDS = intArrayOf(
            R.id.cal_time_0, R.id.cal_time_1, R.id.cal_time_2,
            R.id.cal_time_3, R.id.cal_time_4, R.id.cal_time_5
        )
        private val TITLE_IDS = intArrayOf(
            R.id.cal_title_0, R.id.cal_title_1, R.id.cal_title_2,
            R.id.cal_title_3, R.id.cal_title_4, R.id.cal_title_5
        )
        private val CHECK_IDS = intArrayOf(
            R.id.cal_check_0, R.id.cal_check_1, R.id.cal_check_2,
            R.id.cal_check_3, R.id.cal_check_4, R.id.cal_check_5
        )

        /** Re-renders all calendar widgets off the main thread. Safe to call often. */
        fun requestUpdate(context: Context) {
            val app = context.applicationContext
            scope.launch {
                runCatching {
                    val ids = widgetIds(app)
                    if (ids.isNotEmpty()) renderAll(app, AppWidgetManager.getInstance(app), ids)
                }
            }
        }

        private fun widgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, FlowCalendarWidgetProvider::class.java))

        private suspend fun loadAgenda(context: Context, maxRows: Int): Agenda {
            val dao = FlowDatabase.getInstance(context).flowDao()
            val events = dao.getAllCalendarEvents().map {
                AgendaEventInput(
                    id = it.id,
                    title = it.title,
                    startMillis = it.startEpochMillis,
                    endMillis = it.endEpochMillis,
                    isAllDay = it.isAllDay,
                    isCompleted = it.isCompleted,
                    colorArgb = it.calendarColorHex
                )
            }
            val tasks = dao.getAllTasks().map {
                AgendaTaskInput(
                    id = it.id,
                    title = it.title,
                    dueEpochDay = it.dueDateEpochDay,
                    isCompleted = it.isCompleted,
                    completedAtMillis = it.completedAt,
                    isFlagged = it.isFlagged,
                    isRecurring = !it.recurrenceRuleRaw.isNullOrBlank()
                )
            }
            return CalendarAgenda.build(
                events = events,
                tasks = tasks,
                nowMillis = System.currentTimeMillis(),
                zone = ZoneId.systemDefault(),
                maxRows = maxRows,
                use24h = DateFormat.is24HourFormat(context)
            )
        }

        private suspend fun renderAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return

            val openCalendar = activityIntent(context, ACTION_OPEN_CALENDAR, 401)
            val quickCapture = activityIntent(context, FlowGlassWidgetProvider.ACTION_QUICK_CAPTURE, 402)

            val colorPrimary = ContextCompat.getColor(context, R.color.widget_text_primary)
            val colorSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary)
            val colorTertiary = ContextCompat.getColor(context, R.color.widget_text_tertiary)
            val colorAccent = ContextCompat.getColor(context, R.color.widget_accent)
            val colorOverdue = ContextCompat.getColor(context, R.color.widget_overdue)

            for (id in ids) {
                val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
                val heightDp = (opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                    ?.takeIf { it > 0 }
                    ?: opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                        ?.takeIf { it > 0 }
                    ?: 180)
                val visibleRows = ((heightDp - 76) / 34).coerceIn(0, MAX_ROWS)

                val agenda = loadAgenda(context, visibleRows)
                val views = RemoteViews(context.packageName, R.layout.widget_calendar)

                views.setOnClickPendingIntent(R.id.cal_widget_root, openCalendar)
                views.setOnClickPendingIntent(R.id.cal_header_left, openCalendar)
                views.setOnClickPendingIntent(R.id.cal_btn_add, quickCapture)

                views.setTextViewText(R.id.cal_date_label, agenda.dateLabel)
                val meta = "${agenda.eventCount} event${if (agenda.eventCount == 1) "" else "s"}" +
                    " · ${agenda.openTaskCount} task${if (agenda.openTaskCount == 1) "" else "s"}"
                views.setTextViewText(R.id.cal_meta_label, meta)

                if (agenda.rows.isEmpty() && visibleRows > 0) {
                    views.setViewVisibility(R.id.cal_empty, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.cal_empty, openCalendar)
                } else {
                    views.setViewVisibility(R.id.cal_empty, View.GONE)
                }

                for (i in 0 until MAX_ROWS) {
                    val row = if (i < visibleRows) agenda.rows.getOrNull(i) else null
                    if (row == null) {
                        views.setViewVisibility(ROW_IDS[i], View.GONE)
                        continue
                    }

                    views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                    views.setOnClickPendingIntent(ROW_IDS[i], openCalendar)
                    views.setInt(
                        ROW_IDS[i],
                        "setBackgroundResource",
                        if (row.isNow) R.drawable.widget_row_now_bg else 0
                    )

                    val rawColor = (row.colorArgb and 0xFFFFFFFFL).toInt()
                    val barColor = if (row.isDone) withAlpha(rawColor, 95) else rawColor
                    views.setInt(BAR_IDS[i], "setColorFilter", barColor)

                    views.setTextViewText(TIME_IDS[i], row.timeLabel)
                    views.setTextColor(
                        TIME_IDS[i],
                        when {
                            row.isOverdue -> colorOverdue
                            row.isNow -> colorAccent
                            else -> colorSecondary
                        }
                    )

                    val titleText: CharSequence = if (row.isDone) {
                        SpannableString(row.title).apply {
                            setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    } else {
                        row.title
                    }
                    views.setTextViewText(TITLE_IDS[i], titleText)
                    views.setTextColor(
                        TITLE_IDS[i],
                        if (row.isDone || row.isTomorrow) colorTertiary else colorPrimary
                    )

                    views.setImageViewResource(
                        CHECK_IDS[i],
                        when {
                            row.isDone -> R.drawable.ic_widget_check_checked
                            row.canToggle && row.isOverdue -> R.drawable.ic_widget_check_overdue
                            row.canToggle -> R.drawable.ic_widget_check_unchecked
                            else -> R.drawable.ic_widget_dot
                        }
                    )

                    val checkIntent = if (row.canToggle) {
                        PendingIntent.getBroadcast(
                            context,
                            410 + i,
                            Intent(context, FlowCalendarWidgetProvider::class.java)
                                .setAction(ACTION_TOGGLE)
                                .putExtra(EXTRA_ID, row.id)
                                .putExtra(EXTRA_KIND, row.kind.name),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    } else {
                        openCalendar
                    }
                    views.setOnClickPendingIntent(CHECK_IDS[i], checkIntent)
                }

                if (agenda.hiddenCount > 0) {
                    views.setViewVisibility(R.id.cal_footer, View.VISIBLE)
                    views.setTextViewText(R.id.cal_footer, "+${agenda.hiddenCount} more today · tap to open")
                    views.setOnClickPendingIntent(R.id.cal_footer, openCalendar)
                } else {
                    views.setViewVisibility(R.id.cal_footer, View.GONE)
                }

                mgr.updateAppWidget(id, views)
            }
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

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
    }
}
