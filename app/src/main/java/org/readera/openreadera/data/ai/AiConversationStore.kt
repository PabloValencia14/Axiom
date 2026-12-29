package org.readera.openreadera.data.ai

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class AiMessage(
    val id: Long,
    val isUser: Boolean,
    /** What the user sees; for quick actions it is shorter than [prompt]. */
    val text: String,
    val prompt: String = text,
    /** Pages in the document when the message was written, used to relocate citations after repagination. */
    val pageCount: Int = 0,
    val wholeDocument: Boolean = false
)

data class AiConversation(val messages: List<AiMessage> = emptyList(), val consentedProviders: Set<AiProvider> = emptySet())

/** One private JSON file per book, excluded from cloud backups and Drive sync. */
class AiConversationStore(private val directory: File) {
    @Synchronized
    fun load(bookId: Long): AiConversation = try {
        val json = JSONObject(String(file(bookId).readFully()))
        val messages = json.getJSONArray("messages")
        val providers = json.getJSONArray("consent")
        AiConversation(
            (0 until messages.length()).map { index ->
                val message = messages.getJSONObject(index)
                val text = message.getString("text")
                AiMessage(message.getLong("id"), message.getBoolean("user"), text, message.optString("prompt", text), message.optInt("pages"),
                    message.optBoolean("whole"))
            },
            (0 until providers.length()).mapNotNull { index ->
                AiProvider.entries.firstOrNull { it.name == providers.getString(index) }
            }.toSet()
        )
    } catch (_: IOException) {
        AiConversation()
    } catch (_: org.json.JSONException) {
        AiConversation()
    }

    @Synchronized
    fun save(bookId: Long, conversation: AiConversation) {
        directory.mkdirs()
        val messages = JSONArray()
        conversation.messages.takeLast(MAX_MESSAGES).forEach {
            messages.put(
                JSONObject().put("id", it.id).put("user", it.isUser).put("text", it.text).put("prompt", it.prompt).put("pages", it.pageCount)
                    .put("whole", it.wholeDocument)
            )
        }
        val bytes = JSONObject().put("messages", messages)
            .put("consent", JSONArray(conversation.consentedProviders.map(AiProvider::name))).toString().toByteArray()
        val target = file(bookId)
        val output = target.startWrite()
        try {
            output.write(bytes)
            target.finishWrite(output)
        } catch (error: IOException) {
            target.failWrite(output)
            throw error
        }
    }

    fun recentIds(): List<Long> = directory.listFiles().orEmpty()
        .filter { it.isFile && it.extension == "json" }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { it.nameWithoutExtension.toLongOrNull() }

    private fun file(bookId: Long) = AtomicFile(File(directory, "$bookId.json"))

    private companion object {
        const val MAX_MESSAGES = 200
    }
}
