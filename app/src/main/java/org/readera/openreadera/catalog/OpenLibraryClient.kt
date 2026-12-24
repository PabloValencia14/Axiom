package org.readera.openreadera.catalog

import org.readera.openreadera.core.io.TransferLimits
import org.readera.openreadera.core.io.readBoundedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

import java.io.File

class OpenLibraryClient(
    private val downloader: CatalogDownloader? = null,
    private val client: OkHttpClient = defaultClient()
) {

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(BypassDns.instance)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun search(query: String): List<CatalogBook> = withContext(Dispatchers.IO) {
        val list = mutableListOf<CatalogBook>()
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        // 1. Primary: Internet Archive Open Library API (direct and highly accessible)
        try {
            val sanitized = cleanQuery.replace(Regex("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ\\s]"), " ").trim()
            val encoded = URLEncoder.encode("($sanitized) AND mediatype:(texts)", "UTF-8")
            val url = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier,title,creator,year,description,format,language&output=json&rows=25"

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Axiom/2.0 (Android; EBookReader)")
                .build()

            val resp = client.newCall(req).execute()
            val body = resp.use { it.body?.string() }.orEmpty().trimStart()

            if (!resp.isSuccessful) throw CatalogHttpFailure(resp.code)
            if (body.startsWith("{")) {
                val json = JSONObject(body)
                val docs = json.optJSONObject("response")?.optJSONArray("docs")

                if (docs != null) {
                    for (i in 0 until docs.length()) {
                        val doc = docs.getJSONObject(i)
                        val id = doc.optString("identifier", "")
                        if (id.isBlank()) continue

                        val title = doc.optString("title", "Sin título")
                        val creator = doc.optJSONArray("creator")?.join(", ")?.replace("\"", "") ?: doc.optString("creator", "Autor desconocido")
                        val year = doc.optString("year", "")
                        val desc = doc.optString("description", "Libro de acceso abierto catalogado en Internet Archive / Open Library.")

                        val coverUrl = "https://archive.org/services/img/$id"
                        val formats = doc.optJSONArray("format")
                        val hasEpub = formats != null && (0 until formats.length()).any { formats.optString(it).equals("EPUB", true) }
                        val downloadUrl = if (hasEpub) "https://archive.org/download/$id/$id.epub" else null

                        list.add(
                            CatalogBook(
                                id = "openlibrary_$id",
                                title = title,
                                author = creator,
                                year = year,
                                language = doc.optString("language", ""),
                                extension = if (hasEpub) "EPUB" else "Ficha",
                                filesize = "Internet Archive",
                                rating = "",
                                coverUrl = coverUrl,
                                downloadUrl = downloadUrl,
                                description = desc,
                                source = CatalogSource.OPEN_LIBRARY
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("OpenLibraryClient", "Operation failed: ${e.javaClass.simpleName}")
        }

        // 2. Secondary fallback: try openlibrary.org if archive.org returned no results
        if (list.isEmpty()) {
            try {
                val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
                val url = "https://openlibrary.org/search.json?q=$encoded&fields=key,title,author_name,cover_i,ia,language&limit=20"
                val req = Request.Builder().url(url).header("User-Agent", "Axiom/2.0").build()
                val resp = client.newCall(req).execute()
                val body = resp.use { it.body?.string() }.orEmpty().trimStart()
                if (!resp.isSuccessful) throw CatalogHttpFailure(resp.code)
                if (!body.startsWith("{")) throw java.io.IOException("Respuesta no válida")
                run {
                    val json = JSONObject(body)
                    val docs = json.optJSONArray("docs")
                    if (docs != null) {
                        for (i in 0 until docs.length()) {
                            val doc = docs.getJSONObject(i)
                            val key = doc.optString("key", "").replace("/works/", "")
                            val title = doc.optString("title", "Sin título")
                            val authors = doc.optJSONArray("author_name")?.optString(0, "Desconocido") ?: "Desconocido"
                            val coverId = doc.optLong("cover_i", 0L)
                            val coverUrl = if (coverId > 0) "https://covers.openlibrary.org/b/id/$coverId-M.jpg" else null
                            val ia = doc.optJSONArray("ia")?.optString(0)
                            val dlUrl = if (!ia.isNullOrBlank()) "https://archive.org/download/$ia/$ia.epub" else null

                            list.add(
                                CatalogBook(
                                    id = "openlibrary_${key.ifBlank { i.toString() }}",
                                    title = title,
                                    author = authors,
                                    language = doc.optString("language", ""),
                                    extension = if (dlUrl == null) "Ficha" else "EPUB",
                                    filesize = "Open Library",
                                    rating = "",
                                    coverUrl = coverUrl,
                                    downloadUrl = dlUrl,
                                    description = "Obra catalogada en Open Library / Internet Archive.",
                                    source = CatalogSource.OPEN_LIBRARY
                                )
                            )
                        }
                    }
                }
            } catch (failure: Exception) { throw failure }
        }

        list
    }

    suspend fun downloadBook(
        book: CatalogBook,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (book.downloadUrl.isNullOrBlank()) {
            return@withContext Result.failure(java.io.IOException("Esta ficha no incluye una descarga directa."))
        }
        val selected = downloader ?: return@withContext Result.failure(java.io.IOException("Descargador no disponible."))
        try {
            val archiveId = book.downloadUrl.substringAfter("https://archive.org/download/", "").substringBefore('/')
            require(archiveId.matches(Regex("[A-Za-z0-9._-]+")) && archiveId !in setOf(".", ".."))
            val request = Request.Builder().url("https://archive.org/metadata/$archiveId/files").build()
            val files = CatalogRequestExecutor(client).execute(request).use { response ->
                if (!response.isSuccessful) throw CatalogHttpFailure(response.code)
                val body = checkNotNull(response.body)
                JSONObject(body.byteStream().readBoundedText(TransferLimits.CATALOG_PAGE, body.contentLength()))
                    .getJSONArray("result")
            }
            val name = selectArchiveEpub(files, archiveId)
                ?: throw java.io.IOException("No hay un EPUB público inequívoco para esta edición.")
            val direct = okhttp3.HttpUrl.Builder().scheme("https").host("archive.org")
                .addPathSegment("download").addPathSegment(archiveId).addPathSegment(name).build()
            selected.download(book.copy(downloadUrl = direct.toString()), onProgress)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }
}

internal fun selectArchiveEpub(files: org.json.JSONArray, identifier: String): String? {
    val names = (0 until files.length()).mapNotNull { index ->
        val entry = files.optJSONObject(index) ?: return@mapNotNull null
        if (entry.optBoolean("private") || entry.optString("private") == "1") return@mapNotNull null
        entry.optString("name").takeIf { it.endsWith(".epub", true) && '/' !in it && '\\' !in it }
    }
    return names.firstOrNull { it == "$identifier.epub" } ?: names.singleOrNull()
}
