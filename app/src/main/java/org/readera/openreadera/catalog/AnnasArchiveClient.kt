package org.readera.openreadera.catalog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.readera.openreadera.zlib.ZLibBook
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class AnnasArchiveClient(
    private val context: Context,
    private val downloader: CatalogDownloader
) {
    companion object {
        const val PRIMARY_MIRROR = "https://annas-archive.gl"
        const val BACKUP_MIRROR = "https://annas-archive.pk"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(BypassDns.instance)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val client: OkHttpClient = defaultClient()

    suspend fun search(
        query: String,
        extension: String? = null,
        language: String? = null
    ): List<CatalogBook> = withContext(Dispatchers.IO) {
        val list = mutableListOf<CatalogBook>()
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext emptyList()
        }

        try {
            val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
            val extParam = if (!extension.isNullOrBlank() && extension != "Todos") "&ext=${extension.lowercase()}" else ""
            val langParam = archiveLanguageParameter(language)
            val targetUrl = "$PRIMARY_MIRROR/search?q=$encodedQuery$extParam$langParam"
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/122.0.0.0")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .build()

            val html = client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else throw CatalogHttpFailure(resp.code)
            }

            // Parse MD5 entries: <a href="/md5/([a-fA-F0-9]{32})"[^>]*> ... <h3>Title</h3> ...
            val itemPattern = Pattern.compile(
                "<a\\s+href=\"/md5/([a-fA-F0-9]{32})\"[^>]*>.*?<h3[^>]*>([^<]+)</h3>(?:.*?<div[^>]*italic[^>]*>([^<]+)</div>)?",
                Pattern.CASE_INSENSITIVE or Pattern.DOTALL
            )
            val matcher = itemPattern.matcher(html)

            while (matcher.find()) {
                val md5 = matcher.group(1) ?: continue
                val title = matcher.group(2)?.trim() ?: "Sin título"
                val author = matcher.group(3)?.trim() ?: "Autor en Anna's Archive"

                val detailUrl = "$PRIMARY_MIRROR/md5/$md5"
                val coverUrl = "$PRIMARY_MIRROR/covers/$md5.jpg"

                list.add(
                    CatalogBook(
                        id = "annas_$md5",
                        title = title,
                        author = author,
                        language = language?.takeIf { langParam.isNotEmpty() }.orEmpty(),
                        extension = extension?.takeUnless { it == "Todos" } ?: "Ficha",
                        filesize = "Anna's Archive",
                        rating = "",
                        coverUrl = coverUrl,
                        detailUrl = detailUrl,
                        description = "Libro indexado por Anna's Archive.",
                        source = CatalogSource.ANNAS_ARCHIVE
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
        val id = book.id.removePrefix("annas_")
        if (!id.matches(Regex("[a-fA-F0-9]{32}"))) return@withContext Result.failure(
            java.io.IOException("Identificador de edición no válido."))
        val url = LibGenResolver.resolveByMd5(client, id)
            ?: return@withContext Result.failure(java.io.IOException("Esta edición no está disponible."))
        downloader.download(book.copy(downloadUrl = url), onProgress)
    }
}

internal fun archiveLanguageParameter(language: String?) = when (language?.lowercase()) {
    "spanish", "español", "es" -> "&lang=es"
    "english", "inglés", "en" -> "&lang=en"
    else -> ""
}
