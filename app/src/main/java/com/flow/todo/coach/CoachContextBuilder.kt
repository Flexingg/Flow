package com.flow.todo.coach

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/** Plain-data inputs so the builder is a pure function (and unit-testable on the JVM). */
data class CoachTaskInput(
    val id: String,
    val title: String,
    val dueEpochDay: Long?,
    val isFlagged: Boolean,
    val isCompleted: Boolean,
    val completedAtMillis: Long?,
    val createdAtMillis: Long
)

data class CoachCalendarInput(
    val id: String,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean,
    val isCompleted: Boolean
)

data class CoachInput(
    val nowMillis: Long,
    val zone: ZoneId,
    val tasks: List<CoachTaskInput>,
    val calendar: List<CoachCalendarInput>,
    val momentumToday: Float?,
    val streakDays: Int,
    val sources: CoachDataSources
)

object CoachContextBuilder {

    private const val DAY_MILLIS = 86_400_000L
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.US)

    fun clean(raw: String, maxLen: Int = 70): String {
        val flat = raw.replace(Regex("[\\p{Cntrl}\\s]+"), " ").replace('"', '\'').trim()
        return if (flat.length <= maxLen) flat else flat.take(maxLen - 1).trimEnd() + "…"
    }

    fun build(input: CoachInput): CoachContext {
        val now = Instant.ofEpochMilli(input.nowMillis).atZone(input.zone)
        val hourFraction = now.hour + now.minute / 60.0
        val todayEpochDay = now.toLocalDate().toEpochDay()
        val startOfToday = now.toLocalDate().atStartOfDay(input.zone).toInstant().toEpochMilli()

        val candidates = mutableListOf<CoachTopic>()
        val background = mutableListOf<String>()

        // ---- Tasks ----
        val completedToday = input.tasks.filter {
            it.isCompleted && (it.completedAtMillis ?: 0L) >= startOfToday
        }
        val open = input.tasks.filter { !it.isCompleted }
        val overdue = open.filter { (it.dueEpochDay ?: Long.MAX_VALUE) < todayEpochDay }
        val dueToday = open.filter { it.dueEpochDay == todayEpochDay }

        if (input.sources.todayTasks) {
            val evening = if (hourFraction >= 18.0) 0.15 else 0.0
            overdue.forEach { t ->
                val days = (todayEpochDay - (t.dueEpochDay ?: todayEpochDay)).coerceAtLeast(1)
                candidates += CoachTopic(
                    key = "task:${t.id}",
                    type = TopicType.TASK_TODAY,
                    label = "Task: ${clean(t.title, 30)}",
                    fact = "Task \"${clean(t.title)}\" is overdue by $days day${if (days == 1L) "" else "s"}",
                    status = TopicStatus.OVERDUE,
                    urgency = min(0.95, 0.65 + 0.05 * days + evening),
                    snapshot = 0.0
                )
            }
            dueToday.forEach { t ->
                candidates += CoachTopic(
                    key = "task:${t.id}",
                    type = TopicType.TASK_TODAY,
                    label = "Task: ${clean(t.title, 30)}",
                    fact = "Task \"${clean(t.title)}\" is due today" + if (t.isFlagged) " (flagged)" else "",
                    status = TopicStatus.DUE_SOON,
                    urgency = min(0.9, (if (t.isFlagged) 0.6 else 0.45) + evening),
                    snapshot = 0.0
                )
            }
            completedToday.sortedByDescending { it.completedAtMillis }.take(3).forEach { t ->
                candidates += CoachTopic(
                    key = "task:${t.id}",
                    type = TopicType.TASK_TODAY,
                    label = "Done: ${clean(t.title, 30)}",
                    fact = "Finished \"${clean(t.title)}\" today",
                    status = TopicStatus.DONE,
                    urgency = 0.40,
                    snapshot = 1.0
                )
            }
            background += "Tasks today: ${completedToday.size} done, ${dueToday.size + overdue.size} open" +
                if (overdue.isNotEmpty()) " (${overdue.size} overdue)" else ""
        }

        if (input.sources.backlogTasks) {
            // Backlog = open tasks with no due date (plus flagged tasks due later).
            val dueIds = (overdue + dueToday).map { it.id }.toSet()
            val undated = open.filter { it.dueEpochDay == null }
            val backlog = open.filter { it.id !in dueIds && (it.dueEpochDay == null || it.isFlagged) }
            backlog
                .sortedWith(compareByDescending<CoachTaskInput> { it.isFlagged }.thenBy { it.createdAtMillis })
                .take(4)
                .forEach { t ->
                    val ageDays = ((input.nowMillis - t.createdAtMillis) / DAY_MILLIS).coerceAtLeast(0)
                    candidates += CoachTopic(
                        key = "task:${t.id}",
                        type = TopicType.TASK_BACKLOG,
                        label = "Backlog: ${clean(t.title, 30)}",
                        fact = "Task \"${clean(t.title)}\" has been on the list for $ageDays day${if (ageDays == 1L) "" else "s"}" +
                            (if (t.dueEpochDay == null) " with no due date" else "") +
                            if (t.isFlagged) " (flagged)" else "",
                        status = TopicStatus.INFO,
                        urgency = min(0.5, 0.2 + ageDays * 0.01 + if (t.isFlagged) 0.1 else 0.0),
                        snapshot = 0.0
                    )
                }
            if (undated.size >= 8) {
                candidates += CoachTopic(
                    key = "general:backlog",
                    type = TopicType.TASK_BACKLOG,
                    label = "Undated pile",
                    fact = "${undated.size} open tasks have no due date",
                    status = TopicStatus.INFO,
                    urgency = min(0.5, 0.2 + undated.size / 60.0),
                    snapshot = min(1.0, undated.size / 50.0)
                )
            }
            background += "Backlog: ${undated.size} open tasks with no due date"
        }

        // ---- Calendar ----
        if (input.sources.calendar) {
            val endOfToday = startOfToday + DAY_MILLIS
            input.calendar
                .filter { !it.isAllDay && !it.isCompleted && it.startMillis in startOfToday until endOfToday }
                .forEach { e ->
                    val minsUntil = (e.startMillis - input.nowMillis) / 60_000L
                    val minsSinceEnd = (input.nowMillis - e.endMillis) / 60_000L
                    when {
                        minsUntil in 0..180 -> candidates += CoachTopic(
                            key = "cal:${e.id}",
                            type = TopicType.CALENDAR,
                            label = "Event: ${clean(e.title, 30)}",
                            fact = "Event \"${clean(e.title)}\" starts in ${humanMinutes(minsUntil)}",
                            status = TopicStatus.DUE_SOON,
                            urgency = if (minsUntil <= 45) 0.75 else 0.5,
                            snapshot = 0.0
                        )
                        minsSinceEnd in 30..360 -> candidates += CoachTopic(
                            key = "cal:${e.id}",
                            type = TopicType.CALENDAR,
                            label = "Event: ${clean(e.title, 30)}",
                            fact = "Event \"${clean(e.title)}\" ended ${humanMinutes(minsSinceEnd)} ago and is not checked off",
                            status = TopicStatus.OVERDUE,
                            urgency = 0.30,
                            snapshot = 0.0
                        )
                    }
                }
        }

        // ---- Streak / momentum ----
        if (input.sources.streakAndMomentum) {
            if (input.streakDays >= 2) {
                candidates += CoachTopic(
                    key = "general:streak",
                    type = TopicType.GENERAL,
                    label = "Streak",
                    fact = "${input.streakDays}-day streak of completing at least one task",
                    status = TopicStatus.WINNING,
                    urgency = min(0.6, 0.3 + input.streakDays / 30.0),
                    snapshot = min(1.0, input.streakDays / 30.0)
                )
            }
            background += "Streak: ${input.streakDays} day${if (input.streakDays == 1) "" else "s"}"
        }

        // ---- Day score ----
        val taskScore: Double? = run {
            val denom = completedToday.size + dueToday.size + 0.5 * overdue.size
            if (input.sources.todayTasks && denom > 0.0) completedToday.size / denom else null
        }
        val momentum: Double? = if (input.sources.streakAndMomentum) input.momentumToday?.toDouble() else null

        var weighted = 0.0
        var weights = 0.0
        taskScore?.let { weighted += it * 0.70; weights += 0.70 }
        momentum?.let { weighted += it.coerceIn(0.0, 1.0) * 0.30; weights += 0.30 }
        val raw = if (weights > 0.0) weighted / weights else 0.5
        // Early in the day there is not enough evidence to call it good or bad.
        val confidence = ((hourFraction - 7.0) / 8.0).coerceIn(0.10, 1.0)
        val dayScore = (0.5 + (raw - 0.5) * confidence).coerceIn(0.0, 1.0)

        return CoachContext(
            nowLabel = "${now.format(TIME_FORMAT)} (${partOfDay(now.hour)})",
            hourOfDay = now.hour,
            dayScore = dayScore,
            dayBand = ToneSelector.dayBand(dayScore),
            candidates = candidates,
            background = background
        )
    }

    private fun humanMinutes(minutes: Long): String = when {
        minutes < 1 -> "moments"
        minutes < 60 -> "$minutes min"
        else -> {
            val h = minutes / 60
            val m = minutes % 60
            if (m == 0L) "${h}h" else "${h}h ${m}m"
        }
    }

    private fun partOfDay(hour: Int): String = when {
        hour < 5 -> "night"
        hour < 12 -> "morning"
        hour < 17 -> "afternoon"
        hour < 21 -> "evening"
        else -> "night"
    }
}
