package com.flow.todo.launcher

import com.flow.todo.domain.model.CalendarEventItem
import com.flow.todo.domain.model.TaskItem
import com.flow.todo.domain.tasks.TaskSections
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * What launchers get: version 1 of Flow's summary. Only ever add to it, since widgets on people's phones read these
 * names. Times are Unix seconds; dates are the phone's local `YYYY-MM-DD`.
 */
object LauncherSummary {
    const val VERSION = 1

    /** At most this many open tasks are listed, in the order the Tasks tab shows them. */
    const val MAX_TASKS = 20

    /** At most this many of today's events are listed. */
    const val MAX_EVENTS = 20

    fun json(
        tasks: List<TaskItem>,
        events: List<CalendarEventItem>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): JSONObject {
        val s = TaskSections.build(tasks, today, zone, locale)
        val todayEpoch = today.toEpochDay()
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        // Today's events as the Calendar tab and the app's daily ring count them.
        val todayEvents = events.filter { it.startEpochMillis <= dayEnd && it.endEpochMillis >= dayStart }
            .sortedWith(compareByDescending<CalendarEventItem> { it.isAllDay }.thenBy { it.startEpochMillis })
        val eventsDone = todayEvents.count { it.isCompleted }

        val upcoming = s.upcoming.flatMap { it.tasks }
        val open = s.overdue + s.today + upcoming + s.noDate
        // The same figure as the ring in the app: today's tasks (with overdue) and events, done of all.
        val target = s.overdue.size + s.today.size + s.doneToday.size + todayEvents.size
        val progress = if (target == 0) 0.0 else (s.doneToday.size + eventsDone).toDouble() / target

        return JSONObject()
            .put("v", VERSION)
            .put("date", today.toString())
            .put("open", open.size)
            .put("overdue", s.overdue.size)
            .put("today", s.today.size)
            .put("upcoming", upcoming.size)
            .put("noDate", s.noDate.size)
            .put("flagged", open.count { it.isFlagged })
            .put("doneToday", s.doneToday.size)
            .put("eventsToday", todayEvents.size)
            .put("eventsDone", eventsDone)
            .put("progress", progress)
            .put("tasks", JSONArray(open.take(MAX_TASKS).map { task(it, todayEpoch, today, locale) }))
            .put("events", JSONArray(todayEvents.take(MAX_EVENTS).map(::event)))
            .put("links", links())
    }

    private fun task(t: TaskItem, todayEpoch: Long, today: LocalDate, locale: Locale) = JSONObject()
        .put("id", t.id)
        .put("title", t.title)
        .put("due", t.dueDateEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
        .put("when", TaskSections.dueLabel(t.dueDateEpochDay, today, locale) ?: JSONObject.NULL)
        .put("overdue", (t.dueDateEpochDay ?: Long.MAX_VALUE) < todayEpoch)
        .put("flagged", t.isFlagged)
        .put("recurring", t.recurrenceRule?.isRecurring == true)
        .put("subtasks", t.subtasks.size)
        .put("subtasksDone", t.subtasks.count { it.isCompleted })

    private fun event(e: CalendarEventItem) = JSONObject()
        .put("title", e.title)
        .put("start", e.startEpochMillis / 1000)
        .put("end", e.endEpochMillis / 1000)
        .put("allDay", e.isAllDay)
        .put("done", e.isCompleted)
        .put("color", String.format(Locale.US, "#%06x", e.calendarColorHex and 0xFFFFFFL))
        .put("calendar", e.calendarDisplayName)
        .put("location", e.location)

    /** Flow's own screens, for a widget's taps. */
    private fun links() = JSONObject()
        .put("tasks", "flow://today")
        .put("calendar", "flow://calendar")
        .put("add", "flow://capture")
        .put("voice", "flow://voice")
        .put("settings", "flow://settings")
}
