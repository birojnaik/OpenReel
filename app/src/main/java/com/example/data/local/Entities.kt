package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val prompt: String,
    val codeInput: String = "",
    val codeLanguage: String = "Kotlin",
    val referenceAssetUrisSerialized: String = "",
    val targetDurationMs: Long = 20_000L,
    val aspectRatio: String = "RATIO_16_9",
    val resolution: String = "HD_720P",
    val fps: Int = 30,
    val visualStyle: String = "DARK_CINEMA",
    val directorSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val referenceAssetUris: List<String>
        get() = referenceAssetUrisSerialized
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}

@Entity(
    tableName = "timeline_clips",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class TimelineClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val trackType: String = "VISUAL",
    val orderIndex: Int,
    val title: String,
    val visualPrompt: String,
    val narrationLine: String = "",
    val codeSnippet: String = "",
    val codeLanguage: String = "Kotlin",
    val assetUri: String? = null,
    val startMs: Long,
    val durationMs: Long,
    val transitionType: String = "CROSSFADE",
    val motionPreset: String = "KEN_BURNS",
    val backgroundColorHex: String = "#0D1017",
    val accentColorHex: String = "#F59E0B"
)

@Entity(
    tableName = "text_overlays",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class TextOverlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val text: String,
    val subtitle: String = "",
    val startMs: Long,
    val durationMs: Long,
    val position: String = "LOWER_THIRD",
    val accentHex: String = "#F59E0B"
)

@Entity(
    tableName = "render_jobs",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class RenderJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val projectTitle: String,
    val engineType: String,
    val status: String,
    val progressPercent: Int = 0,
    val currentFrame: Int = 0,
    val totalFrames: Int = 0,
    val currentStage: String = "",
    val resolution: String,
    val aspectRatio: String,
    val fps: Int,
    val durationMs: Long,
    val outputFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val remoteJobId: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "api_cache_entries")
data class ApiCacheEntity(
    @PrimaryKey val cacheKey: String,
    val endpoint: String,
    val payloadJson: String,
    val cachedAtMs: Long = System.currentTimeMillis(),
    val ttlMs: Long = 300_000L
)

data class ProjectWithDetails(
    @Embedded val project: VideoProjectEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val clips: List<TimelineClipEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val overlays: List<TextOverlayEntity>
) {
    val visualClips: List<TimelineClipEntity>
        get() = clips.filter { it.trackType == "VISUAL" }.sortedBy { it.orderIndex }

    val codeClips: List<TimelineClipEntity>
        get() = clips.filter { it.trackType == "CODE" }.sortedBy { it.startMs }

    val sortedOverlays: List<TextOverlayEntity>
        get() = overlays.sortedBy { it.startMs }

    val totalDurationMs: Long
        get() {
            val visualEnd = visualClips.sumOf { it.durationMs }
            val codeEnd = codeClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            val overlayEnd = overlays.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            return maxOf(visualEnd, codeEnd, overlayEnd, 1_000L)
        }
}
