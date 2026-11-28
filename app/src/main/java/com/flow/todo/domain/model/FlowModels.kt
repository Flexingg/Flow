package com.flow.todo.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class FlowTab(val label: String) {
    TASKS("Tasks"),
    CALENDAR("Calendar")
}

enum class RecurrenceType(val label: String) {
    NONE("One-time"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY_DAY("Monthly (Day X)"),
    MONTHLY_NTH_WEEKDAY("Monthly (Nth Weekday)")
}

/**
 * Supports:
 * - DAILY: every [interval] days (default 1)
 * - WEEKLY: every [interval] weeks on [dayOfWeek]
 * - MONTHLY_DAY: on day [dayOfMonth] (1..31) of every month
 * - MONTHLY_NTH_WEEKDAY: on the [nthWeekday] (1=1st, 2=2nd, 3=3rd, 4=4th, -1=Last) [dayOfWeek] of every month
 */
data class RecurrenceRule(
    val type: RecurrenceType = RecurrenceType.NONE,
    val interval: Int = 1,
    val dayOfMonth: Int = LocalDate.now().dayOfMonth,
    val nthWeekday: Int = 1, // 1, 2, 3, 4, or -1 (Last)
    val dayOfWeek: DayOfWeek = LocalDate.now().dayOfWeek
) {
    val isRecurring: Boolean
        get() = type != RecurrenceType.NONE

    fun toDisplayLabel(): String {
        val shortDay = dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        return when (type) {
            RecurrenceType.NONE -> ""
            RecurrenceType.DAILY -> if (interval <= 1) "Daily" else "Every $interval days"
            RecurrenceType.WEEKLY -> if (interval <= 1) "Weekly • $shortDay" else "Every $interval wks • $shortDay"
            RecurrenceType.MONTHLY_DAY -> "Monthly • ${ordinalSuffix(dayOfMonth)}"
            RecurrenceType.MONTHLY_NTH_WEEKDAY -> {
                val nthLabel = when (nthWeekday) {
                    1 -> "1st"
                    2 -> "2nd"
                    3 -> "3rd"
                    4 -> "4th"
                    -1 -> "Last"
                    else -> "${nthWeekday}th"
                }
                "Monthly • $nthLabel $shortDay"
            }
        }
    }

    fun nextOccurrenceAfter(baseEpochDay: Long): Long {
        val baseDate = LocalDate.ofEpochDay(baseEpochDay)
        val safeInterval = interval.coerceAtLeast(1)
        return when (type) {
            RecurrenceType.NONE -> baseEpochDay
            RecurrenceType.DAILY -> baseDate.plusDays(safeInterval.toLong()).toEpochDay()
            RecurrenceType.WEEKLY -> {
                val nextCandidate = baseDate.with(TemporalAdjusters.next(dayOfWeek))
                if (safeInterval == 1) {
                    nextCandidate.toEpochDay()
                } else {
                    baseDate.plusWeeks(safeInterval.toLong()).with(dayOfWeek).toEpochDay()
                }
            }
            RecurrenceType.MONTHLY_DAY -> {
                val nextMonth = YearMonth.from(baseDate).plusMonths(safeInterval.toLong())
                val clampedDay = dayOfMonth.coerceIn(1, nextMonth.lengthOfMonth())
                nextMonth.atDay(clampedDay).toEpochDay()
            }
            RecurrenceType.MONTHLY_NTH_WEEKDAY -> {
                val thisMonthDate = resolveNthWeekday(YearMonth.from(baseDate), nthWeekday, dayOfWeek)
                if (thisMonthDate.isAfter(baseDate) && safeInterval == 1) {
                    thisMonthDate.toEpochDay()
                } else {
                    val nextMonth = YearMonth.from(baseDate).plusMonths(safeInterval.toLong())
                    resolveNthWeekday(nextMonth, nthWeekday, dayOfWeek).toEpochDay()
                }
            }
        }
    }

    fun firstMatchingOrAfter(fromDate: LocalDate): LocalDate {
        return when (type) {
            RecurrenceType.NONE -> fromDate
            RecurrenceType.DAILY -> fromDate
            RecurrenceType.WEEKLY -> {
                if (fromDate.dayOfWeek == dayOfWeek) fromDate
                else fromDate.with(TemporalAdjusters.next(dayOfWeek))
            }
            RecurrenceType.MONTHLY_DAY -> {
                val ym = YearMonth.from(fromDate)
                val clampedThisMonth = ym.atDay(dayOfMonth.coerceIn(1, ym.lengthOfMonth()))
                if (!clampedThisMonth.isBefore(fromDate)) {
                    clampedThisMonth
                } else {
                    val nextYm = ym.plusMonths(1)
                    nextYm.atDay(dayOfMonth.coerceIn(1, nextYm.lengthOfMonth()))
                }
            }
            RecurrenceType.MONTHLY_NTH_WEEKDAY -> {
                val ym = YearMonth.from(fromDate)
                val thisMonthTarget = resolveNthWeekday(ym, nthWeekday, dayOfWeek)
                if (!thisMonthTarget.isBefore(fromDate)) {
                    thisMonthTarget
                } else {
                    resolveNthWeekday(ym.plusMonths(1), nthWeekday, dayOfWeek)
                }
            }
        }
    }

    fun occursOnDate(targetDate: LocalDate, anchorEpochDay: Long?): Boolean {
        val anchorDate = anchorEpochDay?.let { LocalDate.ofEpochDay(it) }
        if (anchorDate != null && targetDate.isBefore(anchorDate)) return false
        if (anchorDate != null && targetDate == anchorDate) return true

        val safeInterval = interval.coerceAtLeast(1)
        return when (type) {
            RecurrenceType.NONE -> anchorDate == targetDate
            RecurrenceType.DAILY -> {
                if (anchorDate == null) true
                else {
                    val daysDiff = targetDate.toEpochDay() - anchorDate.toEpochDay()
                    daysDiff >= 0 && daysDiff % safeInterval == 0L
                }
            }
            RecurrenceType.WEEKLY -> targetDate.dayOfWeek == dayOfWeek
            RecurrenceType.MONTHLY_DAY -> {
                val ym = YearMonth.from(targetDate)
                val expectedDay = dayOfMonth.coerceIn(1, ym.lengthOfMonth())
                targetDate.dayOfMonth == expectedDay
            }
            RecurrenceType.MONTHLY_NTH_WEEKDAY -> {
                val ym = YearMonth.from(targetDate)
                resolveNthWeekday(ym, nthWeekday, dayOfWeek) == targetDate
            }
        }
    }

    fun toStorageString(): String? {
        if (type == RecurrenceType.NONE) return null
        return "${type.name}|$interval|$dayOfMonth|$nthWeekday|${dayOfWeek.name}"
    }

    companion object {
        fun fromStorageString(raw: String?): RecurrenceRule? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val parts = raw.split("|")
                val type = RecurrenceType.valueOf(parts.getOrNull(0) ?: return null)
                if (type == RecurrenceType.NONE) return null
                val interval = parts.getOrNull(1)?.toIntOrNull() ?: 1
                val dayOfMonth = parts.getOrNull(2)?.toIntOrNull() ?: 1
                val nthWeekday = parts.getOrNull(3)?.toIntOrNull() ?: 1
                val dayOfWeek = parts.getOrNull(4)?.let { DayOfWeek.valueOf(it) } ?: DayOfWeek.MONDAY
                RecurrenceRule(
                    type = type,
                    interval = interval,
                    dayOfMonth = dayOfMonth,
                    nthWeekday = nthWeekday,
                    dayOfWeek = dayOfWeek
                )
            }.getOrNull()
        }

        fun resolveNthWeekday(yearMonth: YearMonth, nthWeekday: Int, dayOfWeek: DayOfWeek): LocalDate {
            return if (nthWeekday == -1) {
                yearMonth.atEndOfMonth().with(TemporalAdjusters.lastInMonth(dayOfWeek))
            } else {
                val candidate = yearMonth.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(nthWeekday, dayOfWeek))
                if (candidate.month == yearMonth.month) {
                    candidate
                } else {
                    yearMonth.atEndOfMonth().with(TemporalAdjusters.lastInMonth(dayOfWeek))
                }
            }
        }

        fun ordinalSuffix(day: Int): String {
            if (day in 11..13) return "${day}th"
            return when (day % 10) {
                1 -> "${day}st"
                2 -> "${day}nd"
                3 -> "${day}rd"
                else -> "${day}th"
            }
        }
    }
}

data class SubtaskItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val isCompleted: Boolean = false
) {
    fun toStoragePart(): String {
        val safeTitle = title.replace("|", " ").replace(";;", " ")
        return "$id|${if (isCompleted) 1 else 0}|$safeTitle"
    }

    companion object {
        fun listToStorageString(subtasks: List<SubtaskItem>): String? {
            if (subtasks.isEmpty()) return null
            return subtasks.joinToString(";;") { it.toStoragePart() }
        }

        fun listFromStorageString(raw: String?): List<SubtaskItem> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(";;").mapNotNull { entry ->
                val parts = entry.split("|", limit = 3)
                if (parts.size < 3 || parts[2].isBlank()) null
                else SubtaskItem(
                    id = parts[0].ifBlank { java.util.UUID.randomUUID().toString() },
                    isCompleted = parts[1] == "1",
                    title = parts[2]
                )
            }
        }
    }
}

data class TaskItem(
    val id: String,
    val title: String,
    val notes: String = "",
    val dueDateEpochDay: Long? = null,
    val isFlagged: Boolean = false,
    val isCompleted: Boolean = false,
    val recurrenceRule: RecurrenceRule? = null,
    val subtasks: List<SubtaskItem> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
) {
    val completedSubtasksCount: Int
        get() = subtasks.count { it.isCompleted }

    val totalSubtasksCount: Int
        get() = subtasks.size

    val subtaskProgress: Float
        get() = if (subtasks.isEmpty()) 0f else completedSubtasksCount.toFloat() / subtasks.size.toFloat()
}

/**
 * Multi-Task Draft for Voice Brain-Dump and multi-clause parser
 */
data class ParsedTaskDraft(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val notes: String = "",
    val dueDateEpochDay: Long? = null,
    val isFlagged: Boolean = false,
    val recurrenceRule: RecurrenceRule? = null
)

data class ParsedTaskSuggestion(
    val cleanedTitle: String,
    val dueDateEpochDay: Long? = null,
    val dueDateLabel: String? = null,
    val isFlagged: Boolean = false,
    val recurrenceRule: RecurrenceRule? = null,
    val extractedSubtasks: List<String> = emptyList(),
    val detectedTokens: List<String> = emptyList()
) {
    val hasAnyDetection: Boolean
        get() = dueDateEpochDay != null || isFlagged || recurrenceRule != null || extractedSubtasks.isNotEmpty()
}

data class MomentumPalettePreset(
    val name: String,
    val subtitle: String,
    val stopsHex: List<Long>
)

val DEFAULT_MOMENTUM_STOPS_HEX: List<Long> = listOf(
    0xFFFF3B5CL, // 0% Start: Crimson Red
    0xFFAF52DEL, // 25% Spark: Vivid Purple
    0xFF2F6BFFL, // 50% Flow: Cobalt Blue
    0xFFFFB800L, // 75% Surge: Solar Gold
    0xFF22B35EL  // 100% Complete: Emerald Green
)

val MOMENTUM_COLOR_SWATCHES: List<Pair<String, Long>> = listOf(
    "Crimson" to 0xFFFF3B5CL,
    "Hot Pink" to 0xFFFF2D55L,
    "Rose" to 0xFFFF6482L,
    "Coral" to 0xFFFF6B4AL,
    "Sunset Orange" to 0xFFFF9500L,
    "Solar Gold" to 0xFFFFB800L,
    "Electric Lime" to 0xFFA8E000L,
    "Emerald" to 0xFF22B35EL,
    "Mint Teal" to 0xFF00C7BEL,
    "Aqua Cyan" to 0xFF00D2FFL,
    "Sky Blue" to 0xFF32ADE6L,
    "Cobalt Blue" to 0xFF2F6BFFL,
    "Royal Indigo" to 0xFF5856D6L,
    "Vivid Purple" to 0xFFAF52DEL,
    "Neon Violet" to 0xFFBF5AF2L,
    "Lavender" to 0xFFD4A5FFL
)

val MOMENTUM_PALETTE_PRESETS: List<MomentumPalettePreset> = listOf(
    MomentumPalettePreset(
        name = "Classic Flow",
        subtitle = "Red → Purple → Blue → Gold → Green",
        stopsHex = DEFAULT_MOMENTUM_STOPS_HEX
    ),
    MomentumPalettePreset(
        name = "Oceanic Tide",
        subtitle = "Indigo → Cobalt → Sky → Cyan → Mint",
        stopsHex = listOf(0xFF5856D6L, 0xFF2F6BFFL, 0xFF32ADE6L, 0xFF00D2FFL, 0xFF00C7BEL)
    ),
    MomentumPalettePreset(
        name = "Sunset Ember",
        subtitle = "Pink → Purple → Coral → Orange → Gold",
        stopsHex = listOf(0xFFFF2D55L, 0xFFAF52DEL, 0xFFFF6B4AL, 0xFFFF9500L, 0xFFFFB800L)
    ),
    MomentumPalettePreset(
        name = "Cyber Neon",
        subtitle = "Hot Pink → Violet → Cobalt → Lime → Cyan",
        stopsHex = listOf(0xFFFF2D55L, 0xFFBF5AF2L, 0xFF2F6BFFL, 0xFFA8E000L, 0xFF00D2FFL)
    ),
    MomentumPalettePreset(
        name = "Botanical Zen",
        subtitle = "Coral → Gold → Lime → Emerald → Mint",
        stopsHex = listOf(0xFFFF6B4AL, 0xFFFFB800L, 0xFFA8E000L, 0xFF22B35EL, 0xFF00C7BEL)
    )
)

data class AccessibilityPreferences(
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
    val increasedContrast: Boolean = false,
    val darkThemeOverride: Boolean? = null, // null = follow system, true = dark, false = light
    val useDynamicColor: Boolean = true,
    val useMomentumColorSpectrum: Boolean = true, // Morph across momentumStopHexes based on daily progress
    val momentumStopHexes: List<Long> = DEFAULT_MOMENTUM_STOPS_HEX
)

enum class CloudSyncStatus(val label: String) {
    NOT_CONFIGURED("Cloud Config Needed"),
    SIGNED_OUT("Signed Out"),
    SIGNING_IN("Signing In..."),
    SYNCING("Syncing with Firestore..."),
    SYNCED("Synced with Cloud"),
    ERROR("Sync Error")
}

data class FirebaseCloudConfig(
    val projectId: String = "",
    val applicationId: String = "",
    val apiKey: String = "",
    val webClientId: String = ""
) {
    val isConfigured: Boolean
        get() = projectId.isNotBlank() && applicationId.isNotBlank() && apiKey.isNotBlank()
}

data class CloudSyncState(
    val status: CloudSyncStatus = CloudSyncStatus.SIGNED_OUT,
    val userUid: String? = null,
    val userEmail: String? = null,
    val userDisplayName: String? = null,
    val isGoogleAccount: Boolean = false,
    val lastSyncedMillis: Long = 0L,
    val statusMessage: String = "Sign in with Google to sync tasks & calendar across devices",
    val customConfig: FirebaseCloudConfig = FirebaseCloudConfig(),
    val isFirebaseReady: Boolean = false,
    /** True when the APK ships with the app-wide Firebase project (google-services.json). */
    val usesBundledFirebase: Boolean = false
) {
    val isSignedIn: Boolean
        get() = !userUid.isNullOrBlank()
}

data class CalendarEventItem(
    val id: String,
    val calendarId: Long = 0L,
    val calendarDisplayName: String = "Device Calendar",
    val calendarColorHex: Long = 0xFF2F6BFF,
    val accountName: String = "",
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val isAllDay: Boolean = false,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val source: String = "DEVICE"
) {
    val durationMinutes: Long
        get() = ((endEpochMillis - startEpochMillis) / 60_000L).coerceAtLeast(0L)
}

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val colorHex: Long,
    val isSelected: Boolean = true
)

data class CalendarDailySummary(
    val epochDay: Long,
    val totalEventsCount: Int = 0,
    val completedEventsCount: Int = 0,
    val momentumContribution: Float = 0f
)
