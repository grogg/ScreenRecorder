package com.joshuaglenlee.screenrecorder2.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.FileProvider
import com.joshuaglenlee.screenrecorder2.model.RecordedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OutputTarget(
    val uri: Uri?,
    val displayName: String,
    val fileDescriptor: ParcelFileDescriptor?,
    val filePath: String?,
    val isScopedMediaStore: Boolean,
)

class RecordingsRepository(private val context: Context) {

    private val appContext = context.applicationContext

    fun generateFileName(now: Date = Date()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(now)
        return "ScreenRecorder_${stamp}.mp4"
    }

    fun createOutputTarget(displayName: String = generateFileName()): OutputTarget? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_MOVIES_PATH)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            val pfd = runCatching { resolver.openFileDescriptor(uri, "rw") }.getOrNull()
            if (pfd == null) {
                runCatching { resolver.delete(uri, null, null) }
                return null
            }
            OutputTarget(
                uri = uri,
                displayName = displayName,
                fileDescriptor = pfd,
                filePath = null,
                isScopedMediaStore = true,
            )
        } else {
            val dir = legacyRecordingsDir() ?: return null
            if (!dir.exists() && !dir.mkdirs()) return null
            val file = File(dir, displayName)
            val uri = runCatching {
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            }.getOrNull() ?: Uri.fromFile(file)
            OutputTarget(
                uri = uri,
                displayName = displayName,
                fileDescriptor = null,
                filePath = file.absolutePath,
                isScopedMediaStore = false,
            )
        }
    }

    fun finalizeOutputTarget(target: OutputTarget, keepFile: Boolean) {
        runCatching { target.fileDescriptor?.close() }
        if (target.isScopedMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = target.uri ?: return
            val resolver = appContext.contentResolver
            if (keepFile) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                runCatching { resolver.update(uri, values, null, null) }
            } else {
                runCatching { resolver.delete(uri, null, null) }
            }
        } else if (!keepFile && target.filePath != null) {
            runCatching { File(target.filePath).delete() }
        }
    }

    suspend fun loadRecordings(): List<RecordedVideo> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreRecordings()
        } else {
            queryLegacyRecordings()
        }
    }

    suspend fun loadThumbnail(video: RecordedVideo): Bitmap? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !video.isLegacyFile) {
            runCatching {
                appContext.contentResolver.loadThumbnail(video.uri, Size(320, 320), null)
            }.getOrNull()
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, video.uri)
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    suspend fun deleteRecording(video: RecordedVideo): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (video.isLegacyFile || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val dir = legacyRecordingsDir() ?: return@runCatching false
                val target = File(dir, video.displayName)
                target.exists() && target.delete()
            } else {
                appContext.contentResolver.delete(video.uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    private fun queryMediaStoreRecordings(): List<RecordedVideo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val results = mutableListOf<RecordedVideo>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
        )
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.IS_PENDING} = 0"
        val selectionArgs = arrayOf("${RELATIVE_MOVIES_PATH}%")
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        appContext.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                results += RecordedVideo(
                    id = id,
                    uri = uri,
                    displayName = cursor.getString(nameCol) ?: "ScreenRecorder.mp4",
                    sizeBytes = cursor.getLong(sizeCol),
                    durationMs = cursor.getLong(durCol),
                    dateAddedEpochSec = cursor.getLong(dateCol),
                    width = cursor.getInt(wCol),
                    height = cursor.getInt(hCol),
                    isLegacyFile = false,
                )
            }
        }
        return results
    }

    private fun queryLegacyRecordings(): List<RecordedVideo> {
        val dir = legacyRecordingsDir() ?: return emptyList()
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles { file ->
            file.isFile && file.extension.equals("mp4", ignoreCase = true)
        } ?: return emptyList()

        return files
            .sortedByDescending { it.lastModified() }
            .mapIndexed { idx, file ->
                val uri = runCatching {
                    FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
                }.getOrElse { Uri.fromFile(file) }
                val meta = extractMetadata(file)
                RecordedVideo(
                    id = file.hashCode().toLong() + idx,
                    uri = uri,
                    displayName = file.name,
                    sizeBytes = file.length(),
                    durationMs = meta.durationMs,
                    dateAddedEpochSec = file.lastModified() / 1000L,
                    width = meta.width,
                    height = meta.height,
                    isLegacyFile = true,
                )
            }
    }

    private data class VideoMetadata(val durationMs: Long, val width: Int, val height: Int)

    private fun extractMetadata(file: File): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            VideoMetadata(dur, w, h)
        } catch (_: Exception) {
            VideoMetadata(0L, 0, 0)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun legacyRecordingsDir(): File? {
        val movies = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return null
        return File(movies, FOLDER_NAME)
    }

    companion object {
        const val FOLDER_NAME = "ScreenRecorder"
        val RELATIVE_MOVIES_PATH: String = "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME/"
    }
}
