package org.readera.openreadera.ui.zlib

import org.junit.Assert.*
import org.readera.openreadera.catalog.archiveLanguageParameter
import org.junit.Test
import org.readera.openreadera.catalog.CatalogSource

class CatalogSearchPolicyTest {
    @Test fun selectedSourceNeverFansOut() {
        val sources = CatalogSource.entries.filterNot { it == CatalogSource.ALL }
        assertEquals(sources, catalogSourcesFor(CatalogSource.ALL))
        sources.forEach { assertEquals(listOf(it), catalogSourcesFor(it)) }
    }

    @Test fun independentDownloadsForSameExternalId() {
        assertNotEquals(catalogDownloadKey(CatalogSource.GUTENBERG, "123"),
            catalogDownloadKey(CatalogSource.OPEN_LIBRARY, "123"))
    }

    @Test fun languageCodesMustBeWholeTokens() {
        assertTrue(catalogLanguageMatches("es-ES", "Spanish"))
        assertTrue(catalogLanguageMatches("en, fr", "English"))
        assertFalse(catalogLanguageMatches("Portuguese", "Spanish"))
        assertFalse(catalogLanguageMatches("French", "English"))
        assertTrue(catalogLanguageMatches("", "Todos"))
    }

    @Test fun distinguishQuotaAndTimeout() {
        assertTrue(catalogFailureMessage(CatalogSource.GOOGLE_BOOKS,
            org.readera.openreadera.catalog.CatalogHttpFailure(429)).contains("límite"))
        assertTrue(catalogFailureMessage(CatalogSource.GUTENBERG,
            java.net.SocketTimeoutException()).contains("tiempo de espera"))
    }

    @Test fun matchingIgnoresDiacriticsAndRecognizesLanguageArrays() {
        assertEquals("garcia marquez", catalogSearchText(" García Márquez "))
        assertTrue(catalogLanguageMatches("""["spa","eng"]""", "Español"))
    }

    @Test fun allLanguagesNeverForcesEnglish() {
        assertEquals("", archiveLanguageParameter("Todos"))
        assertEquals("&lang=es", archiveLanguageParameter("Spanish"))
        assertEquals("&lang=en", archiveLanguageParameter("English"))
    }
}
