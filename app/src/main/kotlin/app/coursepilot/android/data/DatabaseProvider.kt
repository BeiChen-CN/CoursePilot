package app.coursepilot.android.data

import android.content.Context
import androidx.room.Room
import app.coursepilot.database.CoursePilotDatabase

object DatabaseProvider {
    @Volatile
    private var instance: CoursePilotDatabase? = null

    fun get(context: Context): CoursePilotDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext,
            CoursePilotDatabase::class.java,
            "coursepilot.db",
        )
            .addMigrations(
                CoursePilotDatabase.MIGRATION_1_2,
                CoursePilotDatabase.MIGRATION_2_3,
                CoursePilotDatabase.MIGRATION_3_4,
            )
            .build()
            .also { instance = it }
    }
}
