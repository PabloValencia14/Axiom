package org.readera.openreadera.ui.reader

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readera.openreadera.data.ai.AiCitations
import org.readera.openreadera.data.ai.AiConversation
import org.readera.openreadera.data.ai.AiConversationStore
import org.readera.openreadera.data.ai.AiDocument
import org.readera.openreadera.data.ai.AiErrorKind
import org.readera.openreadera.data.ai.AiException
import org.readera.openreadera.data.ai.AiMessage
import org.readera.openreadera.data.ai.AiProvider
import org.readera.openreadera.data.ai.AiQuestion
import org.readera.openreadera.data.ai.AiTurn
import org.readera.openreadera.data.ai.ChatGptAuth
import org.readera.openreadera.data.ai.ChatGptClient
import org.readera.openreadera.data.ai.ChatGptModel
import org.readera.openreadera.data.ai.DocumentAssistant
import org.readera.openreadera.data.ai.OpenRouterClient
import org.readera.openreadera.data.security.OpenRouterKeyStore
import java.io.File
import java.io.IOException

class AiActionRequest internal constructor(val description: String) {
    internal val decision = kotlinx.coroutines.CompletableDeferred<Boolean>()
}

data class AiAssistantState(
    val action: AiActionRequest? = null,
    val proposal: org.readera.openreadera.data.ai.PdfProposal? = null,
    val messages: List<AiMessage> = emptyList(),
    val providers: List<AiProvider> = emptyList(),
    val provider: AiProvider? = null,
    val models: List<ChatGptModel> = emptyList(),
    val model: ChatGptModel? = null,
    val favorites: Set<String> = emptySet(),
    val isRunning: Boolean = false,
    val status: String = "",
    val streamingText: String = "",
    val error: AiErrorKind? = null,
    /** Question waiting for the user to accept sending this document to [provider]. */
    val pendingConsent: AiPrompt? = null
)

data class AiPrompt(val label: String, val question: AiQuestion)

/** Owns the conversation about one book, so it survives closing the sheet and rotating the device. */
class AiAssistantController(
    context: Context,
    private val scope: CoroutineScope,
    val bookId: Long,
    private val repository: org.readera.openreadera.data.repository.BookRepository,
    /** Null until the document is open. The key changes whenever page numbers may have changed. */
    private val openDocument: () -> Pair<Any, AiDocument>?
) {
    val isLibrary get() = bookId == 0L
    private val application = context.applicationContext as org.readera.openreadera.OpenReadEraApplication
    internal var navigate: ((String, Long, Int) -> Boolean)? = null

    fun decide(request: AiActionRequest, allow: Boolean) {
        if (_state.value.action === request) request.decision.complete(allow)
    }

    private suspend fun confirmAction(label: String): Boolean {
        val request = AiActionRequest(label)
        return try {
            withContext(Dispatchers.Main.immediate) {
                if (navigate == null) return@withContext false
                _state.update { it.copy(action = request, status = "Esperando tu confirmación…") }
                request.decision.await()
            }
        } finally {
            _state.update { if (it.action === request) it.copy(action = null, status = "Procesando…") else it }
        }
    }

    private val auth = ChatGptAuth.get(context)
    private val chatGpt = ChatGptClient(auth)
    private val keyStore = OpenRouterKeyStore(context)
    private val openRouter = OpenRouterClient(keyStore)
    private val preferences = context.applicationContext.getSharedPreferences("ai_assistant_prefs", Context.MODE_PRIVATE)
    private val store = AiConversationStore(File(context.filesDir, "ai_conversations"))

    private val _state = MutableStateFlow(AiAssistantState())
    val state: StateFlow<AiAssistantState> = _state.asStateFlow()

    private var consented = emptySet<AiProvider>()
    private var loaded = false
    private var answerJob: Job? = null
    /** The question is already in the conversation, so accepting must not add it again. */
    private var consentIsForRetry = false
    private var assistant: Pair<Any, DocumentAssistant>? = null

    init {
        scope.launch {
            val conversation = withContext(Dispatchers.IO) { store.load(bookId) }
            consented = conversation.consentedProviders
            _state.update { it.copy(messages = conversation.messages) }
            loaded = true
        }
        scope.launch { auth.state.collect { refreshProviders() } }
    }

    /** Call when the sheet opens: the OpenRouter key may have changed in settings. */
    fun refreshProviders() {
        scope.launch {
            val hasKey = withContext(Dispatchers.IO) { runCatching { keyStore.hasKey() }.getOrDefault(false) }
            val available = buildList {
                if (auth.isReady) add(AiProvider.CHATGPT)
                if (hasKey) add(AiProvider.OPENROUTER)
            }
            val saved = preferences.getString(KEY_PROVIDER, null)
            _state.update { current ->
                current.copy(
                    providers = available,
                    favorites = preferences.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toSet(),
                    provider = available.firstOrNull { it.name == saved } ?: available.firstOrNull(),
                    models = if (auth.isReady) current.models else emptyList(),
                    model = if (auth.isReady) current.model else null
                )
            }
            if (AiProvider.CHATGPT in available && _state.value.models.isEmpty()) {
                try { loadModels() } catch (error: IOException) { Log.w(TAG, "Model catalog unavailable: ${error.javaClass.simpleName}") }
            }
        }
    }

    data class HistoryItem(val id: Long, val title: String, val preview: String)

    suspend fun history(): List<HistoryItem> = withContext(SAVE_DISPATCHER) {
        val books = repository.getAllBooksList().filterNot { it.isTrash }.associateBy { it.id }
        val current = _state.value.messages
        val ids = store.recentIds()
        val ordered = if (current.isEmpty()) ids else listOf(bookId) + (ids - bookId)
        ordered.mapNotNull { id ->
            val title = if (id == 0L) "Mi biblioteca" else books[id]?.title ?: return@mapNotNull null
            val messages = if (id == bookId) current else store.load(id).messages
            val prompt = messages.lastOrNull { it.isUser } ?: return@mapNotNull null
            HistoryItem(id, title, prompt.text.take(160))
        }
    }

    suspend fun referencedBook(id: Long) = repository.getBookByIdSync(id)?.takeUnless { it.isTrash }

    fun selectProvider(provider: AiProvider) {
        preferences.edit().putString(KEY_PROVIDER, provider.name).apply()
        _state.update { it.copy(provider = provider, error = null) }
    }

    fun selectModel(model: ChatGptModel) {
        val current = _state.value
        if (current.isRunning || model !in current.models) return
        preferences.edit().putString(KEY_MODEL, model.slug).putString(KEY_PROVIDER, AiProvider.CHATGPT.name).apply()
        val selected = configuredModel(model)
        _state.update { it.copy(provider = AiProvider.CHATGPT, model = selected, error = null) }
    }

    fun toggleFavorite(slug: String) {
        val favorites = _state.value.favorites
        val updated = if (slug in favorites) favorites - slug else favorites + slug
        preferences.edit().putStringSet(KEY_FAVORITES, updated).apply()
        _state.update { it.copy(favorites = updated) }
    }

    fun setReasoning(effort: String?, fast: Boolean) {
        val current = _state.value
        val model = current.model ?: return
        if (current.isRunning || current.provider != AiProvider.CHATGPT) return
        val selected = model.configured(effort, fast)
        preferences.edit()
            .putString("effort_${model.slug}", selected.effort)
            .putBoolean("fast_${model.slug}", selected.fast)
            .apply()
        _state.update { it.copy(model = selected) }
    }

    private fun configuredModel(model: ChatGptModel) = model.configured(
        preferences.getString("effort_${model.slug}", null),
        preferences.getBoolean("fast_${model.slug}", false)
    )

    /** Returns whether the question was sent; false also while it waits for consent. */
    fun ask(prompt: AiPrompt): Boolean {
        val current = _state.value
        val provider = current.provider ?: return false
        if (current.isRunning || !loaded) return false
        if (provider !in consented) {
            consentIsForRetry = false
            _state.update { it.copy(pendingConsent = prompt) }
            return false
        }
        append(isUser = true, text = prompt.label, question = prompt.question)
        run(prompt, provider)
        return true
    }

    fun confirmConsent() {
        val prompt = _state.value.pendingConsent ?: return
        val provider = _state.value.provider ?: return
        consented = consented + provider
        _state.update { it.copy(pendingConsent = null) }
        if (consentIsForRetry) {
            save()
            run(prompt, provider)
        } else {
            ask(prompt)
        }
    }

    fun cancelConsent() = _state.update { it.copy(pendingConsent = null) }

    fun retry() {
        val current = _state.value
        val provider = current.provider ?: return
        val last = current.messages.lastOrNull()?.takeIf(AiMessage::isUser) ?: return
        if (current.isRunning) return
        val prompt = AiPrompt(last.text, AiQuestion(last.prompt, last.wholeDocument))
        if (provider !in consented) {
            // The provider changed after the failure, so this question was never approved for it.
            consentIsForRetry = true
            _state.update { it.copy(pendingConsent = prompt) }
            return
        }
        run(prompt, provider)
    }

    fun stop() {
        answerJob?.cancel()
    }

    fun discardProposal() = _state.update { it.copy(proposal = null) }

    fun clear() {
        discardProposal()
        answerJob?.cancel()
        _state.update { it.copy(messages = emptyList(), error = null, streamingText = "", status = "") }
        save()
    }

    /** Text with citations adjusted to the current pagination. */
    fun displayText(message: AiMessage, pageCount: Int): String =
        AiCitations.relocate(message.text, message.pageCount, pageCount)

    private fun run(prompt: AiPrompt, provider: AiProvider) {
        _state.update { it.copy(isRunning = true, error = null, streamingText = "", status = "Preparando el documento…") }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val self = currentCoroutineContext()[Job]
            var failure: AiErrorKind? = null
            try {
                val opened = if (isLibrary) null else currentAssistant() ?: throw AiException(AiErrorKind.GENERAL, "Document is not open")
                val history = _state.value.messages.dropLast(1).map {
                    AiTurn(it.isUser, AiCitations.relocate(if (it.isUser) it.prompt else it.text, it.pageCount, opened?.first?.pageCount ?: 0))
                }
                val onStatus = { status: String -> _state.update { if (answerJob === self) it.copy(status = status) else it } }
                val onText = { delta: String ->
                    _state.update { if (answerJob === self) it.copy(streamingText = it.streamingText + delta) else it }
                }
                val actions = if (provider != AiProvider.CHATGPT) null else org.readera.openreadera.data.ai.AxiomTools(
                    repository, application.preferences, org.readera.openreadera.data.stats.ReadingStatsManager(application),
                    bookId, opened?.first, ::confirmAction
                ) { target, id, page ->
                    withContext(Dispatchers.Main.immediate) {
                        if (navigate == null) return@withContext false
                        if (target == "compartir") {
                            val book = repository.getBookByIdSync(id)?.takeUnless { it.isTrash } ?: return@withContext false
                            val file = File(book.filePath)
                            if (!file.isFile || navigate == null) return@withContext false
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                application, "${application.packageName}.fileprovider", file
                            )
                            val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = application.contentResolver.getType(uri) ?: "application/octet-stream"
                                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            application.startActivity(android.content.Intent.createChooser(share, "Compartir ${book.title}")
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            true
                        } else navigate?.invoke(target, id, page) ?: false
                    }
                }
                withContext(Dispatchers.Default) {
                    if (opened == null) {
                        val model = if (provider == AiProvider.CHATGPT) _state.value.model ?: loadModels() else null
                        org.readera.openreadera.data.ai.LibraryAssistant(repository, chatGpt, openRouter, actions)
                            .answer(model, history, prompt.question.prompt, onStatus, onText)
                        return@withContext
                    }
                    val helper = opened.second
                    helper.appTools = actions
                    when (provider) {
                        AiProvider.CHATGPT -> helper.answerWithChatGpt(
                            _state.value.model ?: loadModels(), history, prompt.question, onStatus, onText
                        )
                        AiProvider.OPENROUTER -> helper.answerWithOpenRouter(history, prompt.question, onStatus, onText)
                    }
                }
                if (_state.value.streamingText.isBlank()) throw AiException(AiErrorKind.GENERAL, "Empty answer")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AiException) {
                Log.w(TAG, "Assistant failed: ${error.kind} ${error.message}")
                failure = error.kind
            } catch (error: IOException) {
                Log.w(TAG, "Assistant connection failed: ${error.javaClass.simpleName}")
                failure = AiErrorKind.OFFLINE
            } catch (error: Exception) {
                Log.w(TAG, "Assistant failed: ${error.javaClass.simpleName}")
                failure = AiErrorKind.GENERAL
            } finally {
                // A cleared or newer conversation must not receive this answer.
                if (answerJob === self && _state.value.messages.lastOrNull()?.isUser == true) {
                    val answer = _state.value.streamingText.trim()
                    if (failure == null && answer.isNotEmpty()) append(isUser = false, text = answer)
                }
                if (answerJob === self) {
                    _state.update { it.copy(isRunning = false, streamingText = "", status = "", error = failure) }
                }
            }
        }
        answerJob = job
        job.start()
    }

    private fun currentAssistant(): Pair<AiDocument, DocumentAssistant>? {
        val (key, document) = openDocument() ?: return null
        val cached = assistant?.takeIf { it.first == key }?.second
        val helper = cached ?: DocumentAssistant(document, chatGpt, openRouter::complete).also { assistant = key to it }
        helper.propose = { edit ->
            val previous = _state.value
            previous.proposal == null && _state.compareAndSet(previous, previous.copy(proposal = edit))
        }
        return document to helper
    }

    private suspend fun loadModels(): ChatGptModel {
        val models = chatGpt.models()
        val saved = preferences.getString(KEY_MODEL, null)
        val selected = configuredModel(models.firstOrNull { it.slug == saved } ?: models.firstOrNull()
            ?: throw AiException(AiErrorKind.NOT_ELIGIBLE, "The account has no available models"))
        _state.update { it.copy(models = models, model = selected) }
        return selected
    }

    private fun append(isUser: Boolean, text: String, question: AiQuestion = AiQuestion(text)) {
        _state.update { current ->
            val message = AiMessage(
                id = (current.messages.maxOfOrNull(AiMessage::id) ?: 0L) + 1, isUser = isUser, text = text, prompt = question.prompt,
                pageCount = openDocument()?.second?.pageCount ?: 0, wholeDocument = question.wholeDocument
            )
            current.copy(messages = current.messages + message)
        }
        save()
    }

    private fun save() {
        val conversation = AiConversation(_state.value.messages, consented)
        CoroutineScope(NonCancellable + SAVE_DISPATCHER).launch {
            try { store.save(bookId, conversation) } catch (error: IOException) { Log.w(TAG, "Unable to save conversation", error) }
        }
    }

    private companion object {
        const val TAG = "AiAssistant"
        const val KEY_PROVIDER = "provider"
        const val KEY_MODEL = "chatgpt_model"
        const val KEY_FAVORITES = "favorite_models"
        /** Single-threaded so an older snapshot never overwrites a newer one. */
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val SAVE_DISPATCHER = Dispatchers.IO.limitedParallelism(1)
    }
}
