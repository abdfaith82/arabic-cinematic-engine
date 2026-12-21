package com.abd.cinematicengine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Created videos live in the app's «فيديوهاتي» list and in Movies. */
object VideoStore {

    fun videosDir(context: Context): File =
        File(context.filesDir, "videos").apply { mkdirs() }

    fun listVideos(context: Context): List<File> =
        videosDir(context).listFiles { f -> f.extension.equals("mp4", true) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun newVideoFile(context: Context, title: String): File {
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim()
            .replace(Regex("\\s+"), "-").take(48).ifEmpty { "فيديو-وثائقي" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(videosDir(context), "$safe-$stamp.mp4")
    }

    /** Copy the finished film into Movies/محرك الوثائقي العربي. Returns Uri or null. */
    fun publishToMovies(context: Context, file: File): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/محرك الوثائقي العربي"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            null
        }
    }

    fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    fun playIntent(context: Context, file: File): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri(context, file), "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    fun shareIntent(context: Context, file: File): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, fileUri(context, file))
            putExtra(Intent.EXTRA_TEXT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "مشاركة الفيديو")
    }

    fun shareFileIntent(context: Context, file: File, mime: String, title: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, fileUri(context, file))
            putExtra(Intent.EXTRA_TEXT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title)
    }

    fun sizeLabel(file: File): String {
        val mb = file.length() / (1024.0 * 1024.0)
        return if (mb >= 1) String.format(Locale.US, "%.1f ميغا", mb)
        else "${file.length() / 1024} كيلوبايت"
    }

    fun dateLabel(file: File): String =
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(file.lastModified()))
}


/** Thumbnails, duration, sidecar SRT/cover helpers for the player/list. */
object VideoMeta {
    fun durationMs(file: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) { 0L } finally { try { r.release() } catch (e: Exception) {} }
    }
    fun thumbnail(file: File): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            r.getFrameAtTime(1_200_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.frameAtTime
        } catch (e: Exception) { null } finally { try { r.release() } catch (e: Exception) {} }
    }
    fun durationLabel(ms: Long): String {
        val sec = (ms / 1000).toInt()
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
    }
    fun srtFile(video: File): File = File(video.parentFile, video.nameWithoutExtension + ".srt")
    fun coverFile(video: File): File = File(video.parentFile, video.nameWithoutExtension + "-غلاف.png")
}
