package org.readera.openreadera.ui.zlib

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.readera.openreadera.catalog.*
import org.readera.openreadera.zlib.ZLibBook
import org.readera.openreadera.zlib.ZLibDownloadState
import org.readera.openreadera.zlib.ZLibraryClient
import java.io.File

data class ZLibUiState(
    val searchQuery: String = "",
    val searchMessage: String? = null,
    val selectedSource: CatalogSource = CatalogSource.ALL,
    val selectedExtension: String = "Todos",
    val selectedLanguage: String = "Todos",
    val isLoading: Boolean = false,
    val books: List<ZLibBook> = emptyList(),
    val downloadStates: Map<String, ZLibDownloadState> = emptyMap(),
    val showAccountDialog: Boolean = false,
    val authenticating: Boolean = false,
    val accountMessage: String? = null,
    val isUserLoggedIn: Boolean = false,
    val userEmail: String? = null,
    val userName: String? = null,
    val customMirror: String = "https://singlelogin.rs",
    val downloadsLeft: Int = 10,
    val statusMessage: String? = null,
    val lastDownloadedBookFile: File? = null,
    val showAuthPromptDialog: Boolean = false,
    val pendingDownloadBook: ZLibBook? = null
)

class ZLibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val catalogDownloader = CatalogDownloader(application)
    private val zlibClient = ZLibraryClient(application)
    private val libgenClient = LibGenClient(downloader = catalogDownloader)
    private val standardEbooksClient = StandardEbooksClient(downloader = catalogDownloader)
    private val ebookeloClient = EbookeloClient(application, downloader = catalogDownloader)
    private val annasArchiveClient = AnnasArchiveClient(application, downloader = catalogDownloader)
    private val gutenbergClient = GutenbergClient(downloader = catalogDownloader)
    private val openLibraryClient = OpenLibraryClient(downloader = catalogDownloader)
    private val googleBooksClient = GoogleBooksClient(downloader = catalogDownloader)

    private val _uiState = MutableStateFlow(
        ZLibUiState(
            isUserLoggedIn = zlibClient.isLoggedIn,
            userEmail = zlibClient.getUserEmail(),
            userName = zlibClient.getUserName(),
            customMirror = zlibClient.mirror,
            downloadsLeft = zlibClient.getDownloadsLimit() - zlibClient.getDownloadsToday(),
            books = emptyList()
        )
    )
    val uiState: StateFlow<ZLibUiState> = _uiState.asStateFlow()

    private var searchJob: kotlinx.coroutines.Job? = null

    fun updateQuery(query: String) {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, books = emptyList(), isLoading = false, searchMessage = null) }
    }

    fun setSource(source: CatalogSource) {
        _uiState.update { it.copy(selectedSource = source) }
        search()
    }

    fun setExtension(extension: String) {
        _uiState.update { it.copy(selectedExtension = extension) }
        search()
    }

    fun setLanguage(language: String) {
        _uiState.update { it.copy(selectedLanguage = language) }
        search()
    }

    fun search() {
        searchJob?.cancel()
        val state = _uiState.value
        val q = state.searchQuery.trim()
        if (q.isEmpty()) return
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, books = emptyList(), searchMessage = null) }
            val sources = catalogSourcesFor(state.selectedSource)
            val results = linkedMapOf<CatalogSource, Result<List<ZLibBook>>>()
            sources.forEach { source ->
                launch {
                    val result = try {
                        val books = when (source) {
                            CatalogSource.LIBGEN -> libgenClient.search(q, state.selectedExtension, state.selectedLanguage)
                            CatalogSource.EBOOKELO -> ebookeloClient.search(q)
                            CatalogSource.GOOGLE_BOOKS -> googleBooksClient.search(q)
                            CatalogSource.STANDARD_EBOOKS -> standardEbooksClient.search(q)
                            CatalogSource.GUTENBERG -> gutenbergClient.search(q, state.selectedLanguage)
                            CatalogSource.OPEN_LIBRARY -> openLibraryClient.search(q)
                            CatalogSource.ANNAS_ARCHIVE -> annasArchiveClient.search(q, state.selectedExtension, state.selectedLanguage)
                            CatalogSource.Z_LIBRARY -> zlibClient.searchBooks(q, state.selectedExtension, state.selectedLanguage)
                            CatalogSource.ALL -> error("Se esperaba un catálogo concreto")
                        }
                        Result.success(books.map { it.copy(source = source) })
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (error: Exception) { Result.failure(error) }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    results[source] = result
                    val done = results.size == sources.size
                    val books = results.values.flatMap { it.getOrNull().orEmpty() }.asSequence()
                        .filter { state.selectedExtension == "Todos" || it.extension.equals(state.selectedExtension, true) }
                        .filter { catalogLanguageMatches(it.language, state.selectedLanguage) }
                        .distinctBy { it.source to it.id }
                        .map { it to calculateRelevanceScore(it, q) }
                        .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.toList()
                    val issue = if (done) results.mapNotNull { (engine, response) ->
                        response.exceptionOrNull()?.let { catalogFailureMessage(engine, it) }
                    }.joinToString("\n").ifBlank { null } else null
                    _uiState.update { it.copy(isLoading = !done, books = books,
                        searchMessage = if (done && books.isEmpty()) issue ?: "No hay coincidencias con estos filtros" else null,
                        statusMessage = if (books.isNotEmpty() && issue != null) issue else it.statusMessage) }
                }
            }
        }
    }

    private fun calculateRelevanceScore(book: ZLibBook, query: String): Int {
        if (query.isBlank()) return 0
        val q = catalogSearchText(query)
        val title = catalogSearchText(book.title)
        val author = catalogSearchText(book.author)
        val desc = catalogSearchText((book.description ?: ""))

        // 1. Exact match with title
        if (title == q) return 10000

        // 2. Title starts with query
        if (title.startsWith(q)) return 5000

        // 3. Title contains exact query phrase
        if (title.contains(q)) return 3000

        // 4. Token analysis
        val stopWords = setOf(
            "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "en", "a", "al", "y", "o", "con", "por", "para", "the", "a", "an", "and", "or", "in", "on", "of", "to"
        )
        val tokens = q.split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.isNotBlank() }
        val significantTokens = tokens.filter { it.length > 2 && !stopWords.contains(it) }
        val effectiveTokens = if (significantTokens.isNotEmpty()) significantTokens else tokens

        var score = 0
        var matchedTitleTokens = 0
        var matchedAuthorTokens = 0
        var matchedDescTokens = 0
        val titleWords = title.split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.isNotBlank() }

        for (token in effectiveTokens) {
            if (title.contains(token)) {
                matchedTitleTokens++
                score += 300
                if (titleWords.contains(token)) {
                    score += 200 // exact word boundary match
                }
            } else if (author.contains(token)) {
                matchedAuthorTokens++
                score += 250
            } else if (desc.contains(token)) {
                matchedDescTokens++
                score += 80
            }
        }

        // Heavy multiplier if all significant tokens appear in the title
        if (matchedTitleTokens == effectiveTokens.size && effectiveTokens.isNotEmpty()) {
            score += 2000
        }

        // Multiplier if author matches all tokens (e.g. searching author name)
        if (matchedAuthorTokens == effectiveTokens.size && effectiveTokens.isNotEmpty()) {
            score += 1500
        }

        // Only drop if query had tokens and 0 tokens matched in title, author, or description
        if (matchedTitleTokens == 0 && matchedAuthorTokens == 0 && matchedDescTokens == 0 && effectiveTokens.isNotEmpty()) {
            return -1000 // drop completely unrelated books
        }

        return score
    }

    fun downloadBook(book: ZLibBook) {
        val isDirectDownload = !book.downloadUrl.isNullOrBlank() && !book.downloadUrl.contains("/book/")

        // If it's a Z-Library restricted book requiring login and user is not logged in
        if (book.source == CatalogSource.Z_LIBRARY && !isDirectDownload && !_uiState.value.isUserLoggedIn) {
            _uiState.update { it.copy(showAuthPromptDialog = true, pendingDownloadBook = book) }
            return
        }

        executeDownload(book)
    }

    fun findOtherEditions(book: ZLibBook) {
        updateQuery(book.title)
        _uiState.update { it.copy(selectedExtension = "Todos") }
        setSource(CatalogSource.ALL)
    }

    fun searchAlternatives() {
        val book = _uiState.value.pendingDownloadBook ?: return
        _uiState.update { it.copy(showAuthPromptDialog = false, pendingDownloadBook = null) }
        findOtherEditions(book)
    }

    fun dismissAuthPrompt() {
        _uiState.update { it.copy(showAuthPromptDialog = false, pendingDownloadBook = null) }
    }

    private fun executeDownload(book: ZLibBook) {
        val key = catalogDownloadKey(book.source, book.id)
        if (_uiState.value.downloadStates[key]?.isDownloading == true) return
        viewModelScope.launch {
            _uiState.update { state ->
                val downloads = state.downloadStates.toMutableMap()
                downloads[key] = ZLibDownloadState(
                    bookId = book.id,
                    progress = 0.05f,
                    isDownloading = true
                )
                state.copy(
                    downloadStates = downloads,
                    statusMessage = "Descargando '${book.title}' vía API (${book.source.displayName})..."
                )
            }

            // Dedicated native API client for each site
            val result = when (book.source) {
                CatalogSource.Z_LIBRARY -> {
                    val zlibRes = if (book.downloadUrl.isNullOrBlank() || book.downloadUrl.contains("/book/")) {
                        zlibClient.downloadBook(book) { progress ->
                            updateDownloadProgress(key, progress)
                        }
                    } else {
                        catalogDownloader.download(book) { progress ->
                            updateDownloadProgress(key, progress)
                        }
                    }

                    zlibRes
                }
                CatalogSource.LIBGEN -> libgenClient.downloadBook(book) { progress ->
                    updateDownloadProgress(key, progress)
                }
                CatalogSource.STANDARD_EBOOKS -> {
                    standardEbooksClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                CatalogSource.EBOOKELO -> {
                    ebookeloClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                CatalogSource.GUTENBERG -> {
                    gutenbergClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                CatalogSource.OPEN_LIBRARY -> {
                    openLibraryClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                CatalogSource.GOOGLE_BOOKS -> {
                    googleBooksClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                CatalogSource.ANNAS_ARCHIVE -> {
                    annasArchiveClient.downloadBook(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
                else -> {
                    catalogDownloader.download(book) { progress ->
                        updateDownloadProgress(key, progress)
                    }
                }
            }

            result.onSuccess { file ->
                _uiState.update { state ->
                    val downloads = state.downloadStates.toMutableMap()
                    downloads[key] = ZLibDownloadState(
                        bookId = book.id,
                        progress = 1f,
                        isDownloading = false,
                        isCompleted = true,
                        savedFilePath = file.absolutePath
                    )
                    state.copy(
                        downloadStates = downloads,
                        statusMessage = "¡'${book.title}' descargado e importado con éxito a tu biblioteca!",
                        lastDownloadedBookFile = file
                    )
                }
            }.onFailure { error ->
                val errorMsg = error.localizedMessage ?: "Error al descargar el libro"
                _uiState.update { state ->
                    val downloads = state.downloadStates.toMutableMap()
                    downloads[key] = ZLibDownloadState(
                        bookId = book.id,
                        isDownloading = false,
                        error = errorMsg
                    )
                    state.copy(
                        downloadStates = downloads,
                        statusMessage = "Error al descargar '${book.title}': $errorMsg"
                    )
                }
            }
        }
    }

    private fun updateDownloadProgress(bookId: String, progress: Float) {
        _uiState.update { state ->
            val downloads = state.downloadStates.toMutableMap()
            val current = downloads[bookId] ?: ZLibDownloadState(bookId = bookId)
            downloads[bookId] = current.copy(
                progress = progress,
                isDownloading = true
            )
            state.copy(downloadStates = downloads)
        }
    }

    fun openAccountDialog(open: Boolean) {
        _uiState.update { it.copy(showAccountDialog = open, accountMessage = null) }
    }

    fun login(email: String, pass: String) = authenticate { zlibClient.login(email, pass) }

    fun loginWithToken(userId: String, userKey: String) =
        authenticate { zlibClient.loginWithToken(userId, userKey) }

    private fun authenticate(request: suspend () -> Result<org.readera.openreadera.zlib.ZLibProfile>) {
        if (_uiState.value.authenticating) return
        _uiState.update { it.copy(authenticating = true, accountMessage = null) }
        viewModelScope.launch {
            request().onSuccess { profile ->
                _uiState.update {
                    it.copy(authenticating = false, isUserLoggedIn = true,
                        userEmail = profile.email, userName = profile.name,
                        downloadsLeft = profile.downloadsLimit - profile.downloadsToday,
                        statusMessage = "Sesión iniciada", showAccountDialog = false)
                }
                val current = _uiState.value
                if (current.searchQuery.isNotBlank() && current.selectedSource in listOf(CatalogSource.ALL, CatalogSource.Z_LIBRARY)) search()
            }.onFailure { error ->
                val message = error.localizedMessage ?: "No se pudo verificar la cuenta."
                _uiState.update { it.copy(authenticating = false, accountMessage = message,
                    statusMessage = if (it.showAccountDialog) null else message) }
            }
        }
    }

    fun logout() {
        if (_uiState.value.authenticating) return
        zlibClient.logout()
        _uiState.update {
            it.copy(
                isUserLoggedIn = false,
                userEmail = null,
                userName = null,
                downloadsLeft = 10,
                statusMessage = "Sesión cerrada en Z-Library."
            )
        }
    }

    fun updateMirror(newMirror: String) {
        if (_uiState.value.authenticating) return
        if (!zlibClient.isValidMirror(newMirror)) {
            _uiState.update { it.copy(accountMessage = "Introduce un servidor HTTPS válido.") }
            return
        }
        zlibClient.mirror = newMirror
        _uiState.update {
            it.copy(
                customMirror = zlibClient.mirror,
                isUserLoggedIn = zlibClient.isLoggedIn,
                userName = zlibClient.getUserName(),
                userEmail = zlibClient.getUserEmail(),
                accountMessage = "Servidor guardado · ${zlibClient.mirror}"
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
