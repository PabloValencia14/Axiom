package org.readera.openreadera.catalog

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArchiveEditionTest {
    @Test fun neverGuessAnAmbiguousOrPrivateEdition() {
        val files = JSONArray("""[{"name":"a.epub"},{"name":"b.epub"},{"name":"id.epub","private":true}]""")
        assertNull(selectArchiveEpub(files, "id"))
        assertEquals("b.epub", selectArchiveEpub(files, "b"))
        assertEquals("other.epub", selectArchiveEpub(JSONArray("""[{"name":"other.epub"}]"""), "id"))
    }

    @Test fun standardBooksResolveOnlyTheSelectedEdition() {
        val book = parseStandardBooks("""<li typeof="schema:Book" about="/ebooks/a/b"><p><a>B</a></p><p class="author">A</p></li>""").single()
        assertEquals("B", book.title)
        val links = """<a href="/ebooks/a/c/downloads/c.epub"></a><a href="/ebooks/a/b/downloads/b.kepub.epub"></a><a href="/ebooks/a/b/downloads/b.epub"></a>"""
        assertEquals("https://standardebooks.org/ebooks/a/b/downloads/b.epub", standardEpubLink(links, book.downloadUrl!!))
    }

    @Test fun publicCatalogsKeepEditionAndOrigin() {
        val result = parseGutenbergResults("""<li class="booklink"><a class="link" href="/ebooks/1342"><span class="title">Pride and Prejudice</span></a></li>""", "en").single()
        assertEquals("https://www.gutenberg.org/ebooks/1342.epub3.images", result.downloadUrl)
        val link = "https://standardebooks.org/ebooks/a/b/downloads/b.epub"
        assertEquals("$link?download-token=test", standardDownloadRedirect("""<meta http-equiv="refresh" content="0; url=/ebooks/a/b/downloads/b.epub?download-token=test">""", link))
        assertNull(standardDownloadRedirect("""<meta http-equiv="refresh" content="0; url=https://other.example/book">""", link))
    }
}
