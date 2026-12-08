package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OpenReelDao {
    // Projects
    @Transaction
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAllProjectsWithDetails(): Flow<List<ProjectWithDetails>>

    @Transaction
    @Query("SELECT * FROM projects WHERE id = :projectId")
    fun observeProjectWithDetails(projectId: Long): Flow<ProjectWithDetails?>

    @Transaction
    @Query("SELECT * FROM projects WHERE id = :projectId")
    suspend fun getProjectWithDetails(projectId: Long): ProjectWithDetails?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: VideoProjectEntity): Long

    @Update
    suspend fun updateProject(project: VideoProjectEntity)

    @Query("UPDATE projects SET updatedAt = :timestamp WHERE id = :projectId")
    suspend fun touchProject(projectId: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)

    // Clips
    @Query("SELECT * FROM timeline_clips WHERE projectId = :projectId ORDER BY trackType, orderIndex ASC")
    suspend fun getClipsForProject(projectId: Long): List<TimelineClipEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(clip: TimelineClipEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClips(clips: List<TimelineClipEntity>)

    @Update
    suspend fun updateClip(clip: TimelineClipEntity)

    @Update
    suspend fun updateClips(clips: List<TimelineClipEntity>)

    @Query("DELETE FROM timeline_clips WHERE id = :clipId")
    suspend fun deleteClipById(clipId: Long)

    @Query("DELETE FROM timeline_clips WHERE projectId = :projectId")
    suspend fun deleteClipsForProject(projectId: Long)

    // Overlays
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOverlay(overlay: TextOverlayEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOverlays(overlays: List<TextOverlayEntity>)

    @Update
    suspend fun updateOverlay(overlay: TextOverlayEntity)

    @Query("DELETE FROM text_overlays WHERE id = :overlayId")
    suspend fun deleteOverlayById(overlayId: Long)

    // Render Jobs
    @Query("SELECT * FROM render_jobs ORDER BY createdAt DESC")
    fun observeAllRenderJobs(): Flow<List<RenderJobEntity>>

    @Query("SELECT * FROM render_jobs WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeRenderJobsForProject(projectId: Long): Flow<List<RenderJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRenderJob(job: RenderJobEntity): Long

    @Update
    suspend fun updateRenderJob(job: RenderJobEntity)

    @Query("DELETE FROM render_jobs WHERE id = :jobId")
    suspend fun deleteRenderJobById(jobId: Long)

    // API Cache
    @Query("SELECT * FROM api_cache_entries WHERE cacheKey = :key LIMIT 1")
    suspend fun getCacheEntry(key: String): ApiCacheEntity?

    @Query("SELECT COUNT(*) FROM api_cache_entries")
    fun observeCacheCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCacheEntry(entry: ApiCacheEntity)

    @Query("DELETE FROM api_cache_entries")
    suspend fun clearApiCache()
}
