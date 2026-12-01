package com.flow.todo.system

import com.flow.todo.domain.model.SubtaskItem
import com.flow.todo.domain.model.TaskItem
import com.flow.todo.domain.nlp.NaturalLanguageTaskParser
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

sealed class FlowDeepLinkCommand {
    data class InstantAdd(
        val task: TaskItem,
        val dueDateLabel: String?
    ) : FlowDeepLinkCommand()

    data class OpenQuickCapture(
        val initialTitle: String = "",
        val autoStartVoice: Boolean = false
    ) : FlowDeepLinkCommand()

    data object OpenToday : FlowDeepLinkCommand()
    data object OpenCalendar : FlowDeepLinkCommand()
    data object OpenSettings : FlowDeepLinkCommand()
}

/**
 * Pure-Kotlin parser for Flow custom intents and `flow://` deep links.
 *
 * Supported deep links:
 * - `flow://add?q=<text>` (also accepts `title` or `text`, plus optional `notes`, `due`, `flag`, `mode=instant|draft`)
 * - `flow://capture?q=<text>` (opens Quick Capture sheet pre-filled with `<text>`)
 * - `flow://voice` (opens Quick Capture with voice dictation)
 * - `flow://today` (opens Tasks tab)
 * - `flow://calendar` (opens Calendar tab)
 * - `flow://settings` (opens Settings, where launchers are allowed to read Flow's summary)
 *
 * Supported custom intent action:
 * - `com.flow.todo.ACTION_ADD_TASK` with extras `title` / `text` / `q` / `android.intent.extra.TEXT`,
 *   optional `notes`, `due`, `flag`, and `instant` (default `true`).
 */
object FlowDeepLink {

    const val SCHEME = "flow"
    const val ACTION_ADD_TASK = "com.flow.todo.ACTION_ADD_TASK"

    const val EXTRA_TITLE = "title"
    const val EXTRA_TEXT = "text"
    const val EXTRA_QUERY = "q"
    const val EXTRA_NOTES = "notes"
    const val EXTRA_DUE = "due"
    const val EXTRA_FLAG = "flag"
    const val EXTRA_INSTANT = "instant"

    fun parseBooleanParam(raw: String?): Boolean? = when (raw?.trim()?.lowercase()) {
        "true", "1", "yes", "y", "on" -> true
        "false", "0", "no", "n", "off" -> false
        else -> null
    }

    fun parseDueParam(
        rawDue: String?,
        today: LocalDate = LocalDate.now()
    ): Pair<Long, String>? {
        val value = rawDue?.trim()?.lowercase() ?: return null
        if (value.isEmpty()) return null
        return when (value) {
            "today", "tonight" -> today.toEpochDay() to "Today"
            "tomorrow", "tmrw", "tmw" -> today.plusDays(1).toEpochDay() to "Tomorrow"
            "weekend", "this_weekend" -> {
                val sat = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                sat.toEpochDay() to "This Weekend"
            }
            "next_week", "nextweek" -> today.plusDays(7).toEpochDay() to "Next Week"
            else -> {
                if (value.startsWith("+")) {
                    val days = value.removePrefix("+").toLongOrNull()
                    if (days != null && days in 0L..3650L) {
                        val target = today.plusDays(days)
                        val label = when (days) {
                            0L -> "Today"
                            1L -> "Tomorrow"
                            else -> "In $days days"
                        }
                        return target.toEpochDay() to label
                    }
                }
                runCatching { LocalDate.parse(value) }
                    .getOrNull()
                    ?.let { parsed ->
                        val label = when (parsed) {
                            today -> "Today"
                            today.plusDays(1) -> "Tomorrow"
                            else -> parsed.toString()
                        }
                        parsed.toEpochDay() to label
                    }
            }
        }
    }

    fun buildTaskFromInput(
        rawTitle: String,
        rawNotes: String = "",
        rawDue: String? = null,
        rawFlag: Boolean? = null,
        today: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<TaskItem, String?>? {
        val trimmedTitle = rawTitle.trim()
        if (trimmedTitle.isEmpty()) return null

        val parsed = NaturalLanguageTaskParser.parse(
            rawTitle = trimmedTitle,
            rawNotes = rawNotes,
            today = today
        )
        val cleanedTitle = parsed.cleanedTitle.ifBlank { trimmedTitle }

        val explicitDue = parseDueParam(rawDue, today)
        val recurrence = parsed.recurrenceRule?.takeIf { it.isRecurring }
        val resolvedDueEpoch = when {
            explicitDue != null -> explicitDue.first
            parsed.dueDateEpochDay != null -> parsed.dueDateEpochDay
            recurrence != null -> recurrence.firstMatchingOrAfter(today).toEpochDay()
            else -> null
        }
        val resolvedDueLabel = when {
            explicitDue != null -> explicitDue.second
            parsed.dueDateLabel != null -> parsed.dueDateLabel
            recurrence != null -> recurrence.toDisplayLabel()
            else -> null
        }

        val isFlagged = (rawFlag == true) || parsed.isFlagged
        val subtasks = parsed.extractedSubtasks.map { SubtaskItem(title = it) }

        val task = TaskItem(
            id = UUID.randomUUID().toString(),
            title = cleanedTitle,
            notes = rawNotes.trim(),
            dueDateEpochDay = resolvedDueEpoch,
            isFlagged = isFlagged,
            isCompleted = false,
            recurrenceRule = recurrence,
            subtasks = subtasks,
            createdAt = nowMillis,
            completedAt = null
        )
        return task to resolvedDueLabel
    }

    fun resolveUri(
        host: String?,
        path: String?,
        queryParams: Map<String, String?>,
        today: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis()
    ): FlowDeepLinkCommand {
        val route = host?.trim()?.lowercase().orEmpty().ifEmpty {
            path?.trim('/')?.substringBefore('/')?.lowercase().orEmpty()
        }

        val rawTitle = queryParams["q"]
            ?: queryParams["title"]
            ?: queryParams["text"]
            ?: ""
        val rawNotes = queryParams["notes"] ?: ""
        val rawDue = queryParams["due"]
        val rawFlag = parseBooleanParam(queryParams["flag"])

        return when (route) {
            "add", "todo", "task", "new" -> {
                val mode = queryParams["mode"]?.trim()?.lowercase()
                val instant = parseBooleanParam(queryParams["instant"])
                    ?: (mode != "draft" && mode != "sheet")
                if (!instant || rawTitle.isBlank()) {
                    FlowDeepLinkCommand.OpenQuickCapture(
                        initialTitle = rawTitle.trim(),
                        autoStartVoice = false
                    )
                } else {
                    val built = buildTaskFromInput(
                        rawTitle = rawTitle,
                        rawNotes = rawNotes,
                        rawDue = rawDue,
                        rawFlag = rawFlag,
                        today = today,
                        nowMillis = nowMillis
                    )
                    if (built != null) {
                        FlowDeepLinkCommand.InstantAdd(built.first, built.second)
                    } else {
                        FlowDeepLinkCommand.OpenQuickCapture()
                    }
                }
            }
            "capture", "quick", "draft" -> FlowDeepLinkCommand.OpenQuickCapture(
                initialTitle = rawTitle.trim(),
                autoStartVoice = false
            )
            "voice", "dictate" -> FlowDeepLinkCommand.OpenQuickCapture(
                initialTitle = "",
                autoStartVoice = true
            )
            "calendar", "cal" -> FlowDeepLinkCommand.OpenCalendar
            "settings" -> FlowDeepLinkCommand.OpenSettings
            "today", "tasks", "" -> FlowDeepLinkCommand.OpenToday
            else -> FlowDeepLinkCommand.OpenToday
        }
    }

    fun formatConfirmationToast(task: TaskItem, dueDateLabel: String?): String {
        val parts = buildList {
            if (!dueDateLabel.isNullOrBlank()) add(dueDateLabel)
            if (task.isFlagged) add("Flagged")
            if (task.subtasks.isNotEmpty()) add("${task.subtasks.size} subtasks")
        }
        return if (parts.isEmpty()) {
            "Added: ${task.title}"
        } else {
            "Added: ${task.title} (${parts.joinToString(" • ")})"
        }
    }
}
