package org.readera.openreadera.zlib

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class ZLibraryFileTest {
    private val source = Request.Builder().url("https://books.example/eapi/book/42/abc/file")
        .header("Cookie", "sample=value").header("remix-userkey", "fixture").header("remix-userid", "42").build()
    private fun answer(req: Request, text: String, type: String = "application/json") =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(text.toResponseBody(type.toMediaType())).build()

    @Test fun followsFileLinkWithoutSendingSessionToFileServer() {
        var calls = 0
        resolveZLibraryFile(source) { request ->
            if (++calls == 1) answer(request, """{"success":1,"error":false,"file":{"downloadLink":"https://files.example/a?signature=abc%2B1"}}""")
            else {
                assertEquals("https://files.example/a?signature=abc%2B1", request.url.toString())
                listOf("Cookie", "remix-userkey", "remix-userid").forEach { assertNull(request.header(it)) }
                answer(request, "PKtest", "application/epub+zip")
            }
        }.use { assertEquals("PKtest", it.body!!.string()) }
        assertEquals(2, calls)
    }

    @Test fun relativeLinkKeepsOriginAndDirectFileStaysReadable() {
        resolveZLibraryFile(source) { request ->
            if (request.url == source.url) answer(request, """{"downloadLink":"/file/42"}""", "text/plain")
            else {
                assertEquals("/file/42", request.url.encodedPath)
                assertEquals("fixture", request.header("remix-userkey"))
                answer(request, "%PDF-1.6", "application/pdf")
            }
        }.use { assertEquals("%PDF-1.6", it.body!!.string()) }
    }

    @Test fun blocksUnsafeDestinationsAndReportsServiceErrorsInsteadOfHttp200() {
        for (text in listOf("""{"file":{"downloadLink":"https://127.0.0.1/a"}}""",
            """{"success":0,"error":"limit reached"}""", """{"success":1}""",
            """{"downloadLink":"https://books.example/eapi/book/42/abc/file"}""")) {
            val error = assertThrows(IOException::class.java) {
                resolveZLibraryFile(source) { answer(it, text) }
            }
            assertFalse(error.message.orEmpty().contains("200"))
        }
    }
}
