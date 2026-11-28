package com.flow.todo.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FlowDao {
    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, isFlagged DESC, createdAt DESC")
    fun observeTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): TaskEntity?

    @Query("SELECT * FROM tasks")
    suspend fun getAllTasks(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("SELECT * FROM calendar_events ORDER BY startEpochMillis ASC")
    fun observeCalendarEvents(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE startEpochMillis >= :startMillis AND startEpochMillis <= :endMillis ORDER BY startEpochMillis ASC")
    fun observeCalendarEventsInRange(startMillis: Long, endMillis: Long): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE id = :eventId LIMIT 1")
    suspend fun getCalendarEventById(eventId: String): CalendarEventEntity?

    @Query("SELECT * FROM calendar_events")
    suspend fun getAllCalendarEvents(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCalendarEvents(events: List<CalendarEventEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCalendarEvent(event: CalendarEventEntity)

    @Query("UPDATE calendar_events SET isCompleted = :isCompleted, completedAt = :completedAt WHERE id = :eventId")
    suspend fun updateCalendarEventCompletion(eventId: String, isCompleted: Boolean, completedAt: Long?)

    @Query("DELETE FROM calendar_events WHERE id = :eventId")
    suspend fun deleteCalendarEvent(eventId: String)

    @Query("DELETE FROM calendar_events WHERE source = :source")
    suspend fun clearCalendarEventsBySource(source: String)
}
