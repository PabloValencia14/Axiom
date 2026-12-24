package org.readera.openreadera.ui.zlib

import org.readera.openreadera.catalog.CatalogSource

internal fun catalogSourcesFor(source: CatalogSource): List<CatalogSource> =
    if (source == CatalogSource.ALL) CatalogSource.entries.filterNot { it == CatalogSource.ALL } else listOf(source)

internal fun catalogLanguageMatches(raw: String, filter: String): Boolean {
    val accepted = when (filter.lowercase()) {
        "español", "spanish", "es" -> setOf("es", "spa", "español", "espanol", "spanish")
        "inglés", "english", "en" -> setOf("en", "eng", "inglés", "ingles", "english")
        else -> return true
    }
    return raw.lowercase().split(Regex("[^\\p{L}]+")).any { it in accepted }
}

internal fun catalogDownloadKey(source: CatalogSource, id: String) = "${source.name}:$id"

internal fun catalogFailureMessage(source: CatalogSource, failure: Throwable): String {
    val reason = when {
        failure is org.readera.openreadera.zlib.CatalogAccessDenied ->
            "El servidor ha denegado la consulta. Comprueba tu sesión o el servidor configurado."
        failure is org.readera.openreadera.catalog.CatalogHttpFailure && failure.status == 429 ->
            "límite de consultas alcanzado. Prueba más tarde o elige otra fuente."
        failure is java.io.InterruptedIOException -> "tiempo de espera agotado. Vuelve a intentarlo."
        failure is java.net.UnknownHostException -> "no se pudo conectar. Comprueba la red."
        failure is org.readera.openreadera.catalog.CatalogHttpFailure -> "error HTTP ${failure.status}."
        else -> "no se obtuvo una respuesta válida."
    }
    return "${source.displayName} · $reason"
}

internal fun catalogSearchText(text: String): String =
    java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").trim()
