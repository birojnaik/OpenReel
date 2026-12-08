package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ExportMediaUtils {

    fun createExportFile(context: Context, projectTitle: String, resolutionLabel: String): File {
        val safeTitle = projectTitle
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "openreel" }
        val safeRes = resolutionLabel.lowercase().replace(Regex("[^a-z0-9]+"), "")
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        return File(dir, "${safeTitle}_${safeRes}_${System.currentTimeMillis()}.mp4")
    }

    /**
     * Zero-permission Gallery export using MediaStore on Android 10+ (API 29+).
     */
    suspend fun saveVideoToGallery(context: Context, sourceFile: File, displayName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!sourceFile.exists()) error("Exported MP4 file no longer exists.")
                val resolver = context.contentResolver
                val cleanName = displayName.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().ifEmpty { "OpenReel" }
                val fileName = "${cleanName}_${System.currentTimeMillis()}.mp4"

                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/OpenReel")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                }

                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create MediaStore gallery entry.")

                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Could not open gallery output stream.")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val readyValues = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, readyValues, null, null)
                }
                "Saved to Movies/OpenReel/$fileName"
            }
        }

    fun buildShareIntent(context: Context, mp4File: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            mp4File
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$title — Created with OpenReel")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
