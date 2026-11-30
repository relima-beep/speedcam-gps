package com.speedcam.gps

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.Executors

/** Sequential export; source MP4 is never deleted. Preview is not modified. */
@UnstableApi
class StabilizedVideoExporter(private val context: Context) {
    private data class Job(val uri: Uri, val strength: RecordingStabilizer.Strength,
                           val result: (Uri?, String) -> Unit)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val queue = ArrayDeque<Job>()
    private var running = false
    private var transformer: Transformer? = null

    fun enqueue(uri: Uri, strength: RecordingStabilizer.Strength, result: (Uri?, String) -> Unit) {
        if (strength == RecordingStabilizer.Strength.OFF || uri == Uri.EMPTY) return
        main.post { queue.add(Job(uri, strength, result)); next() }
    }

    private fun next() {
        if (running || queue.isEmpty()) return
        running = true
        val job = queue.removeFirst()
        worker.execute {
            try {
                val effect = RecordingStabilizer.analyze(context, job.uri, job.strength)
                if (effect == null) { main.post { finish(job, null, "Ingen stabiliserad kopia; originalet finns kvar") }; return@execute }
                val temp = File.createTempFile("speedcam_stab_", ".mp4", context.cacheDir)
                temp.delete()
                main.post {
                    try {
                        val edited = EditedMediaItem.Builder(MediaItem.fromUri(job.uri))
                            .setEffects(Effects(emptyList(), listOf(effect))).build()
                        transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                worker.execute {
                                    val saved = runCatching { publish(temp) }.getOrNull()
                                    temp.delete()
                                    main.post { finish(job, saved, if (saved != null) "Stabiliserad video sparad" else "Exportfel; originalet finns kvar") }
                                }
                            }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                temp.delete(); finish(job, null, "Stabilisering misslyckades; originalet finns kvar")
                            }
                        }).build()
                        transformer!!.start(edited, temp.absolutePath)
                    } catch (e: Exception) {
                        temp.delete(); finish(job, null, "Export kunde inte starta; originalet finns kvar")
                    }
                }
            } catch (e: Exception) {
                main.post { finish(job, null, "Videoanalys misslyckades; originalet finns kvar") }
            }
        }
    }
    private fun finish(job: Job, uri: Uri?, message: String) {
        transformer = null; running = false
        try { job.result(uri, message) } finally { next() }
    }
    private fun publish(file: File): Uri {
        check(file.length() > 0)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "SpeedCam_STABILIZED_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SpeedCamGPS")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) == 1)
            return uri
        } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
    }
}
