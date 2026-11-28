package com.flow.todo.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.flow.todo.domain.model.CalendarEventItem
import com.flow.todo.domain.model.RecurrenceRule
import com.flow.todo.domain.model.SubtaskItem
import com.flow.todo.domain.model.TaskItem

@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["bucketName", "isCompleted"]),
        Index(value = ["dueDateEpochDay"]),
        Index(value = ["projectId"]),
        Index(value = ["completedAt"]),
        Index(value = ["contextTag"])
    ]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String,
    val bucketName: String,
    val dueDateEpochDay: Long?,
    val projectId: String?,
    val isFlagged: Boolean,
    val isCompleted: Boolean,
    val recurrenceRuleRaw: String? = null,
    val healthGoalRaw: String? = null,
    val subtasksRaw: String? = null,
    val contextTag: String? = null,
    val createdAt: Long,
    val completedAt: Long?
)

@Entity(
    tableName = "calendar_events",
    indices = [
        Index(value = ["startEpochMillis"]),
        Index(value = ["isCompleted"]),
        Index(value = ["source"])
    ]
)
data class CalendarEventEntity(
    @PrimaryKey val id: String,
    val calendarId: Long,
    val calendarDisplayName: String,
    val calendarColorHex: Long,
    val accountName: String,
    val title: String,
    val description: String,
    val location: String,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val isAllDay: Boolean,
    val isCompleted: Boolean,
    val completedAt: Long?,
    val source: String
)

fun TaskEntity.toDomain(): TaskItem = TaskItem(
    id = id,
    title = title,
    notes = notes,
    dueDateEpochDay = dueDateEpochDay,
    isFlagged = isFlagged,
    isCompleted = isCompleted,
    recurrenceRule = RecurrenceRule.fromStorageString(recurrenceRuleRaw),
    subtasks = SubtaskItem.listFromStorageString(subtasksRaw),
    createdAt = createdAt,
    completedAt = completedAt
)

/**
 * bucketName / projectId / contextTag / healthGoalRaw are legacy columns kept in the schema so
 * existing `tasks` rows migrate cleanly without a table rebuild.
 */
fun TaskItem.toEntity(): TaskEntity = TaskEntity(
    id = id,
    title = title,
    notes = notes,
    bucketName = LEGACY_BUCKET,
    dueDateEpochDay = dueDateEpochDay,
    projectId = null,
    isFlagged = isFlagged,
    isCompleted = isCompleted,
    recurrenceRuleRaw = recurrenceRule?.toStorageString(),
    healthGoalRaw = null,
    subtasksRaw = SubtaskItem.listToStorageString(subtasks),
    contextTag = null,
    createdAt = createdAt,
    completedAt = completedAt
)

/** Written to the unused legacy bucket column. */
const val LEGACY_BUCKET = "TASK"

fun CalendarEventEntity.toDomain(): CalendarEventItem = CalendarEventItem(
    id = id,
    calendarId = calendarId,
    calendarDisplayName = calendarDisplayName,
    calendarColorHex = calendarColorHex,
    accountName = accountName,
    title = title,
    description = description,
    location = location,
    startEpochMillis = startEpochMillis,
    endEpochMillis = endEpochMillis,
    isAllDay = isAllDay,
    isCompleted = isCompleted,
    completedAt = completedAt,
    source = source
)

fun CalendarEventItem.toEntity(): CalendarEventEntity = CalendarEventEntity(
    id = id,
    calendarId = calendarId,
    calendarDisplayName = calendarDisplayName,
    calendarColorHex = calendarColorHex,
    accountName = accountName,
    title = title,
    description = description,
    location = location,
    startEpochMillis = startEpochMillis,
    endEpochMillis = endEpochMillis,
    isAllDay = isAllDay,
    isCompleted = isCompleted,
    completedAt = completedAt,
    source = source
)
