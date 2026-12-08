package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoProjectEntity::class,
        TimelineClipEntity::class,
        TextOverlayEntity::class,
        RenderJobEntity::class,
        ApiCacheEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OpenReelDatabase : RoomDatabase() {
    abstract fun openReelDao(): OpenReelDao

    companion object {
        @Volatile
        private var INSTANCE: OpenReelDatabase? = null

        fun getInstance(context: Context): OpenReelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OpenReelDatabase::class.java,
                    "openreel_studio.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
