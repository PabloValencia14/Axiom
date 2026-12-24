package org.readera.openreadera.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.readera.openreadera.core.io.TransferLimits
import org.readera.openreadera.core.io.readBoundedText
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

import java.io.File

class GutenbergClient(
    private val downloader: CatalogDownloader? = null,
    private val client: OkHttpClient = defaultClient()
) {

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(BypassDns.instance)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun search(query: String, language: String = "Todos"): List<CatalogBook> = withContext(Dispatchers.IO) {
        val code = when (language) {
            "Spanish" -> "es"
            "English" -> "en"
            else -> ""
        }
        val term = query.trim() + if (code.isEmpty()) "" else " l.$code"
        val url = "https://www.gutenberg.org/ebooks/search/?query=" + URLEncoder.encode(term, "UTF-8")
        try {
            val request = Request.Builder().url(url).header("User-Agent", "Axiom/1.5").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw CatalogHttpFailure(response.code)
                val body = checkNotNull(response.body)
                val html = body.byteStream().readBoundedText(TransferLimits.CATALOG_PAGE, body.contentLength())
                parseGutenbergResults(html, code)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: java.io.IOException) { searchGutendex(query) }
    }

    private suspend fun searchGutendex(query: String): List<CatalogBook> = withContext(Dispatchers.IO) {
        val list = mutableListOf<CatalogBook>()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = if (encoded.isBlank()) {
                "https://gutendex.com/books/?popular"
            } else {
                "https://gutendex.com/books/?search=$encoded"
            }

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Axiom/2.0 (Android; EBookReader)")
                .build()

            val resp = client.newCall(req).execute()
            val body = resp.use { it.body?.string() }.orEmpty().trimStart()
            if (!resp.isSuccessful) throw CatalogHttpFailure(resp.code)
            if (!body.startsWith("{")) throw java.io.IOException("Respuesta no válida")

            if (resp.isSuccessful && body.startsWith("{")) {
                val json = JSONObject(body)
                val results = json.optJSONArray("results") ?: return@withContext emptyList()

                for (i in 0 until results.length()) {
                    val item = results.getJSONObject(i)
                    val id = item.optLong("id").toString()
                    val title = item.optString("title", "Sin título")

                    val authorsArray = item.optJSONArray("authors")
                    val authors = mutableListOf<String>()
                    if (authorsArray != null) {
                        for (a in 0 until authorsArray.length()) {
                            val authorObj = authorsArray.getJSONObject(a)
                            val rawName = authorObj.optString("name", "")
                            if (rawName.contains(",")) {
                                val parts = rawName.split(",").map { it.trim() }
                                authors.add("${parts.getOrNull(1).orEmpty()} ${parts.getOrNull(0).orEmpty()}".trim())
                            } else if (rawName.isNotBlank()) {
                                authors.add(rawName)
                            }
                        }
                    }
                    val authorName = if (authors.isNotEmpty()) authors.joinToString(", ") else "Autor clásico"

                    val langs = item.optJSONArray("languages")
                    val lang = if (langs != null && langs.length() > 0) langs.optString(0, "es").uppercase() else "ES"

                    val formats = item.optJSONObject("formats")
                    var coverUrl: String? = null
                    var downloadUrl: String? = null
                    var ext = "EPUB"

                    if (formats != null) {
                        coverUrl = formats.optString("image/jpeg").takeIf { it.isNotBlank() }
                        val epub = formats.optString("application/epub+zip").takeIf { it.isNotBlank() }
                        val mobi = formats.optString("application/x-mobipocket-ebook").takeIf { it.isNotBlank() }
                        val txt = formats.optString("text/plain; charset=utf-8").takeIf { it.isNotBlank() }

                        when {
                            !epub.isNullOrBlank() -> {
                                downloadUrl = epub
                                ext = "EPUB"
                            }
                            !mobi.isNullOrBlank() -> {
                                downloadUrl = mobi
                                ext = "MOBI"
                            }
                            !txt.isNullOrBlank() -> {
                                downloadUrl = txt
                                ext = "TXT"
                            }
                            else -> Unit
                        }
                    }

                    val summaries = item.optJSONArray("summaries")
                    val summary = if (summaries != null && summaries.length() > 0) summaries.optString(0) else null


                    list.add(
                        CatalogBook(
                            id = "gutenberg_$id",
                            title = title,
                            author = authorName,
                            language = lang,
                            extension = if (downloadUrl == null) "Ficha" else ext,
                            filesize = "Dominio Público",
                            rating = "",
                            coverUrl = coverUrl,
                            downloadUrl = downloadUrl,
                            description = summary,
                            source = CatalogSource.GUTENBERG
                        )
                    )
                }
            }
        } catch (e: Exception) {
            throw e
        }
        list
    }

    suspend fun downloadBook(
        book: CatalogBook,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (downloader != null) {
            downloader.download(book, onProgress)
        } else {
            Result.failure(Exception("Descargador no inicializado para Gutenberg."))
        }
    }
}

internal fun parseGutenbergResults(html: String, code: String): List<CatalogBook> {
    val doc = Jsoup.parse(html, "https://www.gutenberg.org/")
    val books = doc.select("li.booklink a.link").mapNotNull { item ->
        val id = item.attr("href").removePrefix("/ebooks/").toLongOrNull() ?: return@mapNotNull null
        val title = item.select(".title").text().ifBlank { return@mapNotNull null }
        CatalogBook(
            id = "gutenberg_$id", title = title, author = item.select(".subtitle").text(),
            language = code, extension = "EPUB", filesize = "Dominio público", rating = "",
            coverUrl = item.selectFirst("img")?.absUrl("src"),
            downloadUrl = "https://www.gutenberg.org/ebooks/$id.epub3.images",
            source = CatalogSource.GUTENBERG
        )
    }
    if (books.isEmpty() && !doc.text().contains("No records found", true)) throw java.io.IOException("Respuesta no reconocida")
    return books
}
