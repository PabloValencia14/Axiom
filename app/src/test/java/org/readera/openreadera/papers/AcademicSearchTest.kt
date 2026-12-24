package org.readera.openreadera.papers

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class AcademicSearchTest {
    private var calls = 0

    private fun client(xml: String, status: Int = 200): AcademicPapersClient {
        val network = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").body(xml.toResponseBody()).build()
        }.build()
        return AcademicPapersClient(RuntimeEnvironment.getApplication(), network)
    }

    @Test fun noUnrequestedQueryOrSampleResults() = runBlocking {
        val client = client("<feed></feed>")
        assertTrue(client.searchPapers(" ").isEmpty())
        assertEquals(0, calls)
        assertTrue(client.searchPapers("sin coincidencias").isEmpty())
        assertEquals(1, calls)
    }

    @Test fun errorDoesNotBecomeARecommendation() {
        for (code in listOf(200, 503)) {
            assertThrows(IOException::class.java) {
                runBlocking { client("<html>error</html>", code).searchPapers("test") }
            }
        }
    }
}
