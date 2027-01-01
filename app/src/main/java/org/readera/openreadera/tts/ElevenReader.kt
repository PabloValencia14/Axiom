package org.readera.openreadera.tts

import android.content.*
import android.media.session.*
import android.net.Uri
import android.service.notification.NotificationListenerService
import androidx.core.content.FileProvider
import java.io.File

// Android requires an enabled listener for MediaSessionManager. Never read notifications.
class ElevenSessionAccess : NotificationListenerService()

internal object ElevenReader {
    const val PACKAGE = "io.elevenlabs.readerapp"
    fun access(context: Context) = ComponentName(context, ElevenSessionAccess::class.java)
    fun installed(context: Context) = context.packageManager.getLaunchIntentForPackage(PACKAGE) != null
    fun openStore(context: Context) {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE")).setPackage("com.android.vending")
        try { context.startActivity(link) } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE")))
        }
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.narration", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, file.nameWithoutExtension)
            clipData = ClipData.newRawUri(file.name, uri)
        }
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/plain")
        for (intent in listOf(view, send)) {
            intent.setPackage(PACKAGE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return
            }
        }
        throw ActivityNotFoundException()
    }

    fun sessions(context: Context): List<MediaController> =
        try {
            context.getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(access(context)).filter { it.packageName == PACKAGE }
        } catch (_: SecurityException) { emptyList() }
}

internal data class ReadingExport(val file: File, val pages: List<Pair<Int, String>>, val selection: Boolean = false, val linkedTitle: String? = null) {
    val mediaTitle get() = linkedTitle ?: file.nameWithoutExtension
    fun position(ms: Long, duration: Long): Pair<Int, Int>? {
        if (selection || duration <= 0 || ms !in 0..duration || pages.isEmpty()) return null
        val length = pages.sumOf { it.second.length.toLong() }
        var offset = (ms.toDouble() / duration * length).toLong().coerceAtMost(length - 1)
        for ((page, text) in pages) {
            if (offset < text.length) {
                var i = offset.toInt()
                while (i > 0 && text[i].isWhitespace()) i--
                while (i > 0 && !text[i - 1].isWhitespace()) i--
                return page to i
            }
            offset -= text.length
        }
        return null
    }
}

// Some ElevenReader sessions keep playing after their position reaches the reported duration.
// Anchor the tail once. Never advance on pause or count a fresh timestamp twice.
internal class ElevenClock {
    private var tailStart: Long? = null
    private var tailMs = 0L
    fun read(position: Long, duration: Long, updated: Long, now: Long, speed: Float, playing: Boolean): Long {
        val running = playing && speed > 0 && speed.isFinite()
        val timestamp = if (updated in 1..now) updated else now
        if (position < duration) {
            tailStart = null
            tailMs = 0
            return position + if (running) ((now - timestamp) * speed).toLong() else 0
        }
        if (!running) {
            tailStart = null
            return duration + tailMs
        }
        val start = tailStart ?: (timestamp - (tailMs / speed).toLong()).also { tailStart = it }
        tailMs = ((now - start) * speed).toLong()
        return duration + tailMs
    }
}
