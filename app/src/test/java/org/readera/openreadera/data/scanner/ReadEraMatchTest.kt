package org.readera.openreadera.data.scanner

import org.junit.Assert.*
import org.junit.Test
import org.readera.openreadera.data.model.Book

class ReadEraMatchTest {
    private val first = Book(title = "Serie I", filePath = "/a/Un prefijo muy largo I.pdf", format = "pdf", sha1 = "a".repeat(40))
    private val second = first.copy(title = "Serie II", filePath = "/b/Un prefijo muy largo II.pdf", sha1 = "b".repeat(40))
    private val books = listOf(first, second)
    @Test fun noPartialOrContradictoryMatch() {
        assertNull(matchReadEraBook(books, "", "Un prefijo muy largo", "Serie"))
        assertNull(matchReadEraBook(books, "", "Un prefijo muy largo I", "Serie II"))
        assertNull(matchReadEraBook(books, "c".repeat(40), "", "Serie I"))
    }
    @Test fun exactIdentityWinsAndDuplicatesAreSkipped() {
        assertEquals(second, matchReadEraBook(books, "book/" + "B".repeat(40), "", "Serie I"))
        assertEquals(first, matchReadEraBook(books, "", "", "serie i"))
        assertNull(matchReadEraBook(books + second.copy(title = first.title), "", "", first.title))
    }
}
