package com.trekkova.tk01.platform.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackSessionEntity::class,
        BreadcrumbEntity::class,
        WaypointEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TrekkovaDatabase : RoomDatabase() {
    abstract fun navigationDao(): NavigationDao

    companion object {
        const val DATABASE_NAME: String = "trekkova_tk01.db"

        @Volatile
        private var instance: TrekkovaDatabase? = null

        fun getInstance(context: Context): TrekkovaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TrekkovaDatabase::class.java,
                    DATABASE_NAME,
                )
                    // Spec Section 2.4: atomic WAL persistence survives sudden battery loss or process death.
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
