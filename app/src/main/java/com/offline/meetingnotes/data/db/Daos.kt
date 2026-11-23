package com.offline.meetingnotes.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class SessionSummaryRow(
    val id: String,
    val startedAt: Long,
    val endedAt: Long?,
    val title: String,
    val segmentCount: Int,
    val speakerCount: Int,
)

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SessionEntity)

    @Update
    suspend fun update(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE id = :id")
    fun observe(id: String): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: String): SessionEntity?

    @Query("UPDATE sessions SET title = :title WHERE id = :id")
    suspend fun rename(id: String, title: String)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT id FROM sessions WHERE title LIKE '%' || :query || '%' ESCAPE '\\'")
    suspend fun idsMatchingTitle(query: String): List<String>

    @Query("SELECT * FROM sessions WHERE startedAt < :cutoff")
    suspend fun olderThan(cutoff: Long): List<SessionEntity>

    @Query(
        """
        SELECT s.id AS id, s.startedAt AS startedAt, s.endedAt AS endedAt, s.title AS title,
               (SELECT COUNT(*) FROM segments g WHERE g.sessionId = s.id) AS segmentCount,
               (SELECT COUNT(*) FROM speakers p WHERE p.sessionId = s.id) AS speakerCount
        FROM sessions s
        ORDER BY s.startedAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<SessionSummaryRow>>
}

@Dao
interface SegmentDao {
    @Insert
    suspend fun insert(segment: SegmentEntity): Long

    @Query("SELECT * FROM segments WHERE sessionId = :sessionId ORDER BY startMs ASC")
    fun observe(sessionId: String): Flow<List<SegmentEntity>>

    @Query("SELECT * FROM segments WHERE sessionId = :sessionId ORDER BY startMs ASC")
    suspend fun list(sessionId: String): List<SegmentEntity>

    @Query("UPDATE segments SET speakerId = :speakerId WHERE id = :id")
    suspend fun setSpeaker(id: Long, speakerId: Int)

    @Query("DELETE FROM segments WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)

    @Query("UPDATE segments SET text = :text WHERE id = :id")
    suspend fun updateText(id: Long, text: String)

    @Query("SELECT DISTINCT sessionId FROM segments WHERE text LIKE '%' || :query || '%' ESCAPE '\\'")
    suspend fun matchingSessionIds(query: String): List<String>

    @Query("SELECT COUNT(*) FROM segments WHERE sessionId = :sessionId")
    suspend fun count(sessionId: String): Int
}

@Dao
interface SpeakerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(speaker: SpeakerEntity)

    @Query("SELECT * FROM speakers WHERE sessionId = :sessionId ORDER BY speakerId ASC")
    fun observe(sessionId: String): Flow<List<SpeakerEntity>>

    @Query("SELECT * FROM speakers WHERE sessionId = :sessionId ORDER BY speakerId ASC")
    suspend fun list(sessionId: String): List<SpeakerEntity>

    @Query("UPDATE speakers SET label = :label WHERE sessionId = :sessionId AND speakerId = :speakerId")
    suspend fun setLabel(sessionId: String, speakerId: Int, label: String)

    @Query("DELETE FROM speakers WHERE sessionId = :sessionId")
    suspend fun clear(sessionId: String)
}
