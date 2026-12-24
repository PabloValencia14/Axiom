package org.readera.openreadera.papers

import android.content.Context
import android.util.Log
import android.system.Os
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.readera.openreadera.catalog.CatalogRequestExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.readera.openreadera.data.scanner.StorageScanner
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class AcademicPapersClient internal constructor(
    private val context: Context,
    network: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build(),
    private val directory: () -> File = StorageScanner::getAppBooksDirectory
) {

    companion object {
        private const val TAG = "AcademicPapersClient"
        private const val MAX_PDF_BYTES = 100L * 1024 * 1024
        private val downloads = Mutex()
    }

    private val requests = CatalogRequestExecutor(network)

    suspend fun resolveReference(reference: PaperReference): AcademicPaper = ReferencedPaperResolver(requests).resolve(reference)

    suspend fun searchPapers(
        query: String,
        category: String? = null
    ): List<AcademicPaper> = withContext(Dispatchers.IO) {
        val results = mutableListOf<AcademicPaper>()
        try {
            val cleanQ = query.trim()
            if (cleanQ.isEmpty()) return@withContext emptyList()
            val catPrefix = when (category) {
                "Informática / CS" -> "cat:cs* AND "
                "Física" -> "cat:physics* AND "
                "Matemáticas" -> "cat:math* AND "
                "Biología" -> "cat:q-bio* AND "
                "Finanzas / Economía" -> "cat:q-fin* AND "
                "Estadística" -> "cat:stat* AND "
                else -> ""
            }

            val searchQuery = if (catPrefix.isNotBlank()) "${catPrefix}all:$cleanQ" else "all:$cleanQ"
            val encodedQuery = URLEncoder.encode(searchQuery, "UTF-8")
            val url = "https://export.arxiv.org/api/query?search_query=$encodedQuery&start=0&max_results=25&sortBy=relevance&sortOrder=descending"

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Axiom Academic)")
                .build()

            val resp = requests.execute(req)
            val xml = resp.use { it.body?.string() ?: "" }

            if (!resp.isSuccessful || !xml.contains("<feed") || !xml.contains("</feed>") || xml.contains("arxiv.org/api/errors")) {
                throw java.io.IOException("Respuesta no válida de arXiv")
            }
            run {
                val entryPattern = Pattern.compile("<entry>(.*?)</entry>", Pattern.DOTALL)
                val entryMatcher = entryPattern.matcher(xml)

                while (entryMatcher.find()) {
                    val entryContent = entryMatcher.group(1) ?: continue

                    // Title
                    val titleMatch = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL).matcher(entryContent)
                    val rawTitle = if (titleMatch.find()) titleMatch.group(1)?.replace(Regex("""\s+"""), " ")?.trim() ?: "Sin título" else "Sin título"

                    // Id / arXiv Link
                    val idMatch = Pattern.compile("<id>(.*?)</id>", Pattern.DOTALL).matcher(entryContent)
                    val rawId = if (idMatch.find()) idMatch.group(1)?.trim() ?: "" else ""
                    val cleanId = rawId.substringAfterLast("/abs/")

                    // Summary
                    val sumMatch = Pattern.compile("<summary>(.*?)</summary>", Pattern.DOTALL).matcher(entryContent)
                    val rawSummary = if (sumMatch.find()) sumMatch.group(1)?.replace(Regex("""\s+"""), " ")?.trim() ?: "" else ""

                    // Published year
                    val pubMatch = Pattern.compile("<published>(.*?)</published>", Pattern.DOTALL).matcher(entryContent)
                    val pubDate = if (pubMatch.find()) pubMatch.group(1)?.trim() ?: "" else ""
                    val year = if (pubDate.length >= 4) pubDate.take(4) else ""

                    // Authors
                    val authors = mutableListOf<String>()
                    val authorPattern = Pattern.compile("<author>\\s*<name>(.*?)</name>\\s*</author>", Pattern.DOTALL)
                    val authMatcher = authorPattern.matcher(entryContent)
                    while (authMatcher.find()) {
                        authMatcher.group(1)?.trim()?.let { authors.add(it) }
                    }

                    // Primary category
                    val catMatch = Pattern.compile("<arxiv:primary_category[^>]*term=\"([^\"]+)\"", Pattern.DOTALL).matcher(entryContent)
                    val primaryCat = if (catMatch.find()) catMatch.group(1) ?: "cs" else "cs"

                    // PDF URL
                    val pdfMatch = Pattern.compile("<link[^>]*title=\"pdf\"[^>]*href=\"([^\"]+)\"", Pattern.DOTALL).matcher(entryContent)
                    var pdfUrl = if (pdfMatch.find()) pdfMatch.group(1) ?: "" else ""
                    if (pdfUrl.isBlank() && cleanId.isNotBlank()) {
                        pdfUrl = "https://arxiv.org/pdf/$cleanId.pdf"
                    }
                    if (pdfUrl.startsWith("http://")) {
                        pdfUrl = pdfUrl.replace("http://", "https://")
                    }
                    if (!pdfUrl.endsWith(".pdf") && !pdfUrl.contains(".pdf")) {
                        pdfUrl = "$pdfUrl.pdf"
                    }

                    if (rawTitle.isNotBlank() && cleanId.isNotBlank()) {
                        results.add(
                            AcademicPaper(
                                id = cleanId,
                                title = rawTitle,
                                authors = authors,
                                publishedYear = year,
                                summary = rawSummary,
                                primaryCategory = primaryCat,
                                pdfUrl = pdfUrl
                            )
                        )
                    }
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { throw java.io.IOException("No se pudo consultar arXiv", error) }

        results
    }

    suspend fun downloadPaper(paper: AcademicPaper, onProgress: (Float) -> Unit): Result<File> = withContext(Dispatchers.IO) {
        downloads.withLock {
            var temporary: File? = null
            try {
                val downloadDir = directory()
                check(downloadDir.isDirectory || downloadDir.mkdirs()) { "No se pudo crear la carpeta de papers." }
                val targetFile = File(downloadDir, paperFileName(paper.id, paper.title, paper.authors))
                if (targetFile.exists()) {
                    validatePdf(targetFile)
                    indexPaper(targetFile, paper)
                    onProgress(1f)
                    return@withLock Result.success(targetFile)
                }
                val req = Request.Builder().url(paper.pdfUrl).header("User-Agent", "Axiom/Android (paper download)").build()
                val tempFile = File.createTempFile(".paper-", ".part", downloadDir)
                temporary = tempFile
                requests.execute(req).use { response ->
                    check(response.isSuccessful) { "No se pudo descargar el PDF (HTTP ${response.code})." }
                    val body = response.body ?: error("La descarga está vacía.")
                    val length = body.contentLength()
                    require(length <= MAX_PDF_BYTES) { "El PDF supera el límite de 100 MB." }
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    FileOutputStream(tempFile).use { output ->
                        body.byteStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count == -1) break
                                totalBytes += count
                                require(totalBytes <= MAX_PDF_BYTES) { "El PDF supera el límite de 100 MB." }
                                output.write(buffer, 0, count)
                                if (length > 0) onProgress((totalBytes.toFloat() / length).coerceIn(0f, .99f))
                            }
                        }
                    }
                    check(length < 0 || totalBytes == length) { "La descarga del PDF está incompleta." }
                }
                validatePdf(tempFile)
                currentCoroutineContext().ensureActive()
                Os.rename(tempFile.absolutePath, targetFile.absolutePath)
                indexPaper(targetFile, paper)
                onProgress(1f)
                try {
                    val syncManager = org.readera.openreadera.sync.GoogleDriveSyncManager(context)
                    if (syncManager.isDriveConnected() && syncManager.isAutoSyncEnabled)
                        syncManager.triggerImmediateBackgroundSync()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { }
                Result.success(targetFile)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { Result.failure(java.io.IOException("No se pudo descargar o validar el PDF. Puede estar restringido o no disponible.")) }
            finally { temporary?.delete() }
        }
    }

    private fun validatePdf(file: File) {
        require(file.length() in 5..MAX_PDF_BYTES) { "El archivo descargado no es un PDF válido." }
        val header = file.inputStream().use { input -> ByteArray(5).also { check(input.read(it) == 5) } }
        require(header.contentEquals("%PDF-".toByteArray(Charsets.US_ASCII))) { "La dirección no ha devuelto un PDF." }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer -> check(renderer.pageCount > 0) }
        }
    }

    private suspend fun indexPaper(file: File, paper: AcademicPaper) {
        val app = context.applicationContext as? org.readera.openreadera.OpenReadEraApplication ?: return
        if (app.repository.getBookByPath(file.absolutePath) != null) return
        val book = StorageScanner.scanSingleFile(context, file) ?: return
        app.repository.updateBook(book.copy(title = paper.title, author = paper.authors.take(3).joinToString(", ") +
            if (paper.authors.size > 3) " et al." else ""))
    }
}
