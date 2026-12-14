package io.github.skyarse.planlet.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AccountEntity::class,
        ProjectEntity::class,
        SectionEntity::class,
        TaskEntity::class,
        PendingOpEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PlanletDatabase : RoomDatabase() {
    abstract fun dao(): PlanletDao

    companion object {
        @Volatile
        private var instance: PlanletDatabase? = null

        fun get(context: Context): PlanletDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlanletDatabase::class.java,
                    "planlet.db"
                ).build().also { instance = it }
            }
    }
}
