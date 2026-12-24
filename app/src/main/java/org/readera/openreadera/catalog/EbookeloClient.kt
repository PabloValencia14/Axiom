package org.readera.openreadera.catalog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class EbookeloClient(
    private val context: Context,
    private val downloader: CatalogDownloader,
    private val client: OkHttpClient = defaultClient()
) {

    companion object {
        const val BASE_URL = "https://ww2.ebookelo.com"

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
        if (cleanQuery.isBlank()) {
            return@withContext emptyList()
        }

        try {
            val encodedQuery = java.net.URLEncoder.encode(cleanQuery, "UTF-8")
            val req = Request.Builder()
                .url("$BASE_URL/search/$encodedQuery/page/1")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
                .header("Referer", "$BASE_URL/")
                .build()

            val html = client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            } ?: throw java.io.IOException("Respuesta no disponible")

            // Pattern for cards:
            // <a href="/ebook/84966/la-victoria-de-orwell" ...> ... <h3 class="title">...</h3> <span class="autor">...</span>
            val itemRegex = Pattern.compile(
                "<a\\s+href=\"(/ebook/(\\d+)/[^\"]+)\"[^>]*>.*?<h3\\s+class=\"title\">([^<]+)</h3>\\s*<span\\s+class=\"autor\">([^<]+)</span>(?:.*?<div\\s+class=\"idioma\">.*?<span>([^<]+)</span>)?",
                Pattern.CASE_INSENSITIVE or Pattern.DOTALL
            )
            val matcher = itemRegex.matcher(html)

            while (matcher.find()) {
                val relUrl = matcher.group(1) ?: ""
                val bookId = matcher.group(2) ?: ""
                val title = matcher.group(3)?.trim() ?: "Sin título"
                val author = matcher.group(4)?.trim() ?: "Autor desconocido"
                val rawLang = matcher.group(5)?.trim() ?: "Español"
                val cleanLang = if (rawLang.contains("espanol", true) || rawLang.contains("español", true) || rawLang.isBlank()) "Español" else rawLang

                val coverUrl = "$BASE_URL/images/cover/t/$bookId.jpg"
                val detailUrl = "$BASE_URL$relUrl"

                list.add(
                    CatalogBook(
                        id = "ebookelo_$bookId",
                        title = title,
                        author = author,
                        language = cleanLang,
                        extension = "EPUB",
                        filesize = cleanLang,
                        rating = "",
                        coverUrl = coverUrl,
                        detailUrl = detailUrl,
                        description = "Ficha de eBookelo.",
                        source = CatalogSource.EBOOKELO
                    )
                )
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
        downloader.download(book, onProgress)
    }
}
