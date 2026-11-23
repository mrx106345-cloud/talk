package com.offline.meetingnotes.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val title: String,
    val refined: Boolean = false,
    val audioPath: String? = null,
)

@Entity(tableName = "speakers", primaryKeys = ["sessionId", "speakerId"])
data class SpeakerEntity(
    val sessionId: String,
    val speakerId: Int,
    val label: String,
)

@Entity(tableName = "segments", indices = [Index("sessionId")])
data class SegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val startMs: Long,
    val endMs: Long,
    val speakerId: Int,
    val text: String,
)
