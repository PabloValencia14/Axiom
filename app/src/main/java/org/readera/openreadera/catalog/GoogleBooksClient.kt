package org.readera.openreadera.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class GoogleBooksClient(
    private val downloader: CatalogDownloader? = null,
    private val client: OkHttpClient = defaultClient()
) {

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(BypassDns.instance)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun search(query: String): List<CatalogBook> = withContext(Dispatchers.IO) {
        val list = mutableListOf<CatalogBook>()
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        try {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val url = "https://www.googleapis.com/books/v1/volumes?q=$encoded&maxResults=20"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36")
                .header("Accept", "application/json")
                .build()

            val body = client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else throw CatalogHttpFailure(resp.code)
            }

            if (body.trimStart().startsWith("{")) {
                val json = JSONObject(body)
                val items = json.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val item = items.getJSONObject(i)
                        val id = item.optString("id", "")
                        if (id.isBlank()) continue
                        val vol = item.optJSONObject("volumeInfo") ?: continue

                        val title = vol.optString("title", "Sin título")
                        val authorsArray = vol.optJSONArray("authors")
                        val authors = if (authorsArray != null && authorsArray.length() > 0) {
                            (0 until authorsArray.length()).map { authorsArray.getString(it) }.joinToString(", ")
                        } else {
                            "Autor desconocido"
                        }

                        val publisher = vol.optString("publisher", "")
                        val publishedDate = vol.optString("publishedDate", "")
                        val description = vol.optString("description", "")
                        val rawCover = vol.optJSONObject("imageLinks")?.optString("thumbnail")
                            ?: vol.optJSONObject("imageLinks")?.optString("smallThumbnail")
                        val coverUrl = rawCover?.replace("http://", "https://")

                        val rawLang = vol.optString("language", "es")
                        val cleanLang = if (rawLang.equals("es", true)) "Español" else rawLang.uppercase()

                        val access = item.optJSONObject("accessInfo")
                        val direct = listOf("epub", "pdf").firstNotNullOfOrNull { format ->
                            access?.optJSONObject(format)?.optString("downloadLink")
                                ?.takeIf { it.startsWith("https://") }?.let { format.uppercase() to it }
                        }
                        val pageCount = vol.optInt("pageCount", 0)
                        val filesizeStr = if (pageCount > 0) "$pageCount págs." else "Google Books"

                        list.add(
                            CatalogBook(
                                id = "gbooks_$id",
                                title = title,
                                author = authors,
                                year = publishedDate.take(4),
                                language = cleanLang,
                                extension = direct?.first ?: "Ficha",
                                filesize = filesizeStr,
                                rating = "",
                                coverUrl = coverUrl,
                                downloadUrl = direct?.second,
                                description = if (description.isNotBlank()) description else "Obra indexada en Google Books (${if (publisher.isNotBlank()) "$publisher, " else ""}$publishedDate).",
                                source = CatalogSource.GOOGLE_BOOKS
                            )
                        )
                    }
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
        if (book.downloadUrl.isNullOrBlank()) {
            return@withContext Result.failure(java.io.IOException("Esta ficha no incluye una descarga directa."))
        }
        downloader?.download(book, onProgress)
            ?: Result.failure(java.io.IOException("Descargador no disponible."))
    }
}
