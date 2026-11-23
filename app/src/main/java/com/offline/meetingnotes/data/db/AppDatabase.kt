package com.offline.meetingnotes.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SessionEntity::class, SpeakerEntity::class, SegmentEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao
    abstract fun segments(): SegmentDao
    abstract fun speakers(): SpeakerDao

    companion object {
        fun build(context: Context): AppDatabase =
            // No destructive fallback: bumping the schema version without a Migration
            // must fail loudly rather than silently wipe every recorded session.
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "meeting-notes.db")
                .build()
    }
}
