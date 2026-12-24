package org.readera.openreadera.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.readera.openreadera.core.io.TransferLimits
import org.readera.openreadera.core.io.readBoundedText
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class StandardEbooksClient(
    private val downloader: CatalogDownloader,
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
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        parseStandardBooks(fetchPage("https://standardebooks.org/ebooks?query=$encoded"))
    }

    private fun fetchPage(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "Axiom/1.5").build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CatalogHttpFailure(response.code)
            val body = checkNotNull(response.body)
            body.byteStream().readBoundedText(TransferLimits.CATALOG_PAGE, body.contentLength())
        }
    }

    suspend fun downloadBook(
        book: CatalogBook,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val page = requireNotNull(book.downloadUrl)
            require(page.startsWith("https://standardebooks.org/ebooks/"))
            val link = standardEpubLink(fetchPage(page), page)
                ?: throw java.io.IOException("La ficha no incluye un EPUB disponible.")
            val request = Request.Builder().url(link).build()
            val direct = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw CatalogHttpFailure(response.code)
                val body = checkNotNull(response.body)
                if (body.contentType()?.subtype?.contains("html") == true) {
                    val html = body.byteStream().readBoundedText(TransferLimits.CATALOG_PAGE, body.contentLength())
                    standardDownloadRedirect(html, link) ?: throw java.io.IOException("Enlace de descarga no disponible.")
                } else link
            }
            downloader.download(book.copy(downloadUrl = direct), onProgress)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }
}

internal fun parseStandardBooks(html: String): List<CatalogBook> {
    val doc = Jsoup.parse(html, "https://standardebooks.org/")
    return doc.select("li[typeof='schema:Book']").mapNotNull { item ->
        val path = item.attr("about")
        if (!path.startsWith("/ebooks/")) return@mapNotNull null
        val title = item.selectFirst("p a")?.text()?.trim().orEmpty()
        if (title.isBlank()) return@mapNotNull null
        CatalogBook(
            id = "se_$path", title = title, author = item.select(".author").text(),
            language = "English", extension = "EPUB", filesize = "", rating = "",
            coverUrl = item.selectFirst("img")?.absUrl("src"),
            downloadUrl = "https://standardebooks.org$path", source = CatalogSource.STANDARD_EBOOKS
        )
    }
}

internal fun standardEpubLink(html: String, page: String): String? =
    Jsoup.parse(html, page).select("a[href]").asSequence().map { it.absUrl("href") }
        .firstOrNull { it.startsWith("$page/downloads/") && it.endsWith(".epub") && !it.endsWith(".kepub.epub") }

internal fun standardDownloadRedirect(html: String, link: String): String? {
    val content = Jsoup.parse(html).selectFirst("meta[http-equiv=refresh]")?.attr("content") ?: return null
    val target = java.net.URI(link).resolve(content.substringAfter("url=", "").trim()).toString()
    return target.takeIf { it.startsWith("$link?download-token=") }
}
