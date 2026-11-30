package com.flow.todo.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.InvalidationTracker
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.flow.todo.launcher.LauncherDataProvider

@Database(
    entities = [TaskEntity::class, CalendarEventEntity::class],
    version = 10,
    exportSchema = false
)
abstract class FlowDatabase : RoomDatabase() {

    abstract fun flowDao(): FlowDao

    companion object {
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS goals")
                db.execSQL("DROP TABLE IF EXISTS projects")
                db.execSQL("DROP TABLE IF EXISTS daily_history")
            }
        }

        @Volatile
        private var INSTANCE: FlowDatabase? = null

        fun getInstance(context: Context): FlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FlowDatabase::class.java,
                    "flow_database"
                )
                    .addMigrations(MIGRATION_9_10)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { db ->
                        // Every write to tasks or events, from the app, its widgets, quick add or sync, tells
                        // launchers showing Flow's summary to read it again.
                        val app = context.applicationContext
                        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(arrayOf("tasks", "calendar_events")) {
                            override fun onInvalidated(tables: Set<String>) = LauncherDataProvider.dataChanged(app)
                        })
                        INSTANCE = db
                    }
            }
        }
    }
}
