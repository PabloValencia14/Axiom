package org.readera.openreadera.zlib

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NativeAccountTest {
    private fun api(code: Int, json: String): ZLibraryClient {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("Fixture").body(json.toResponseBody()).build()
        }.build()
        org.readera.openreadera.data.security.useTestSecretKey()
        return ZLibraryClient(RuntimeEnvironment.getApplication(), client)
    }

    @Test fun rejectedCredentialsAndUnverifiedTokensRemainLoggedOut() = runBlocking {
        val api = api(400, """{"success":0,"error":"Access denied"}""")
        assertTrue(api.login("reader@example.org", "test").isFailure)
        assertTrue(api.loginWithToken("12", "fixture").isFailure)
        assertFalse(api.isLoggedIn)
        assertNull(api.getSavedCookies())
    }

    @Test fun changingServerClearsAccountAndInvalidUrlsAreRejected() = runBlocking {
        val api = api(200, """{"success":1,"user":{"id":12,"name":"Reader","remix_userkey":"fixture"}}""")
        assertTrue(api.login("reader@example.org", "test").isSuccess)
        assertTrue(api.isLoggedIn)
        assertFalse(api.isValidMirror("http://example.org"))
        api.mirror = "https://books.example"
        assertFalse(api.isLoggedIn)
        assertNull(api.getSavedCookies())
        assertEquals("https://books.example", api.mirror)
    }

    @Test fun profileMustBelongToRequestedAccount() = runBlocking {
        val api = api(200, """{"success":1,"user":{"id":77}}""")
        assertTrue(api.loginWithToken("12", "fixture").isFailure)
        assertFalse(api.isLoggedIn)
    }

    @Test fun distinguishesLoginRejectionsWithoutEchoingTheResponse() = runBlocking {
        suspend fun failure(reason: String) = api(400, """{"success":0,"error":"$reason"}""")
            .login("reader@example.org", "test").exceptionOrNull()!!.message!!
        assertTrue(failure("Incorrect email or password").contains("correo o la contraseña"))
        assertTrue(failure("Access denied").contains("API"))
        assertTrue(failure("Too many attempts").contains("Demasiados"))
        assertTrue(failure("Captcha required").contains("verificación"))
        assertFalse(failure("private@example.org").contains("@"))
    }

    @Test fun formPreservesPasswordAndEscapesSpecialCharacters() {
        val form = loginForm(" reader+books@example.org ", " +&ñ=% ")
        assertEquals(2, form.size)
        assertEquals("reader+books@example.org", form.value(0))
        assertEquals(" +&ñ=% ", form.value(1))
    }
}
