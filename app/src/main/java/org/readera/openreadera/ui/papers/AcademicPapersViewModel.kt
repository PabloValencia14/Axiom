package org.readera.openreadera.ui.papers

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.readera.openreadera.papers.AcademicPaper
import org.readera.openreadera.papers.AcademicPapersClient
import org.readera.openreadera.papers.PaperDownloadState
import java.io.File

data class PapersUiState(
    val searchQuery: String = "",
    val searchMessage: String? = null,
    val selectedCategory: String = "Todos",
    val isLoading: Boolean = false,
    val papers: List<AcademicPaper> = emptyList(),
    val downloadStates: Map<String, PaperDownloadState> = emptyMap(),
    val statusMessage: String? = null,
    val lastDownloadedFile: File? = null
)

class AcademicPapersViewModel(application: Application) : AndroidViewModel(application) {

    private val client = AcademicPapersClient(application)

    private val _uiState = MutableStateFlow(PapersUiState())
    val uiState: StateFlow<PapersUiState> = _uiState.asStateFlow()

    private var searchJob: kotlinx.coroutines.Job? = null

    fun updateQuery(query: String) {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, isLoading = false, papers = emptyList(), searchMessage = null) }
    }

    fun setCategory(category: String) {
        _uiState.update { it.copy(selectedCategory = category) }
        search()
    }

    fun search() {
        searchJob?.cancel()
        val state = _uiState.value
        val query = state.searchQuery.trim()
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, searchMessage = null, papers = emptyList()) }
            try {
                val results = client.searchPapers(query, state.selectedCategory.takeUnless { it == "Todos" })
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _uiState.update { it.copy(isLoading = false, papers = results,
                    searchMessage = if (results.isEmpty()) "No hay artículos que coincidan con la búsqueda" else null) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                _uiState.update { it.copy(isLoading = false, searchMessage = "No se pudo consultar arXiv. Vuelve a intentarlo.") }
            }
        }
    }

    fun downloadPaper(paper: AcademicPaper) {
        viewModelScope.launch {
            _uiState.update { state ->
                val downloads = state.downloadStates.toMutableMap()
                downloads[paper.id] = PaperDownloadState(
                    paperId = paper.id,
                    progress = 0.05f,
                    isDownloading = true
                )
                state.copy(
                    downloadStates = downloads,
                    statusMessage = "Descargando '${paper.title}'..."
                )
            }

            val result = client.downloadPaper(paper) { progress ->
                _uiState.update { state ->
                    val downloads = state.downloadStates.toMutableMap()
                    downloads[paper.id] = PaperDownloadState(
                        paperId = paper.id,
                        progress = progress,
                        isDownloading = progress < 1f,
                        isCompleted = progress >= 1f
                    )
                    state.copy(downloadStates = downloads)
                }
            }

            result.onSuccess { file ->
                _uiState.update { state ->
                    val downloads = state.downloadStates.toMutableMap()
                    downloads[paper.id] = PaperDownloadState(
                        paperId = paper.id,
                        progress = 1f,
                        isDownloading = false,
                        isCompleted = true,
                        savedFilePath = file.absolutePath
                    )
                    state.copy(
                        downloadStates = downloads,
                        statusMessage = "¡Paper '${paper.title}' descargado con éxito!",
                        lastDownloadedFile = file
                    )
                }
            }.onFailure { error ->
                _uiState.update { state ->
                    val downloads = state.downloadStates.toMutableMap()
                    downloads[paper.id] = PaperDownloadState(
                        paperId = paper.id,
                        isDownloading = false,
                        error = error.localizedMessage
                    )
                    state.copy(
                        downloadStates = downloads,
                        statusMessage = "Error al descargar el paper: ${error.localizedMessage ?: "desconocido"}"
                    )
                }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
