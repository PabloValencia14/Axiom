package org.readera.openreadera.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import okio.Buffer
import java.io.IOException

/** Runs a blocking OkHttp call that is aborted as soon as the coroutine is cancelled. */
@OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
internal suspend fun <T> Call.executeCancellable(block: suspend (Response) -> T): T = withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    val handle = context[Job]?.invokeOnCompletion(onCancelling = true) { cause ->
        if (cause != null) cancel()
    }
    try {
        execute().use { block(it) }
    } catch (error: IOException) {
        context.ensureActive()
        throw error
    } finally {
        handle?.dispose()
    }
}

/** Reads the body as text and fails instead of buffering more than [maxBytes]. */
internal fun Response.readTextLimited(maxBytes: Long): String {
    val source = body?.source() ?: return ""
    val buffer = Buffer()
    while (source.read(buffer, 8L * 1024) >= 0) {
        if (buffer.size > maxBytes) throw IOException("Response is too large")
    }
    return buffer.readUtf8()
}
