package org.readera.openreadera.catalog

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

object LibGenResolver {

    const val BASE_URL = "https://libgen.li"

    private val internalClient = OkHttpClient.Builder()
        .dns(BypassDns.instance)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun resolveByMd5(client: OkHttpClient = internalClient, md5: String): String? =
        resolveByMd5(CatalogRequestExecutor(client), md5)

    private fun resolveByMd5(executor: CatalogRequestExecutor, md5: String): String? {
        val cleanMd5 = md5.trim().lowercase()
        if (cleanMd5.length != 32) return null

        try {
            val adsUrl = "$BASE_URL/ads.php?md5=$cleanMd5"
            val req = Request.Builder()
                .url(CatalogUrlSecurity.checkedUrl(adsUrl))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Referer", "$BASE_URL/index.php?req=$cleanMd5")
                .build()

            val html = executor.execute(req).use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            } ?: return null

            val matcher = Pattern.compile("href=[\"'](get\\.php\\?md5=[^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
            if (matcher.find()) {
                val rel = matcher.group(1) ?: return null
                return "$BASE_URL/$rel"
            }
        } catch (e: Exception) {
            android.util.Log.w("LibGenResolver", "Operation failed: ${e.javaClass.simpleName}")
        }
        return null
    }
}
