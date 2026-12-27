package org.readera.openreadera.data.ai

import android.content.Context
import android.os.Looper
import android.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.readera.openreadera.data.security.SecretCipher
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatGptAuthTest {
    private val context = RuntimeEnvironment.getApplication()
    private val preferences = context.getSharedPreferences("chatgpt_test", Context.MODE_PRIVATE)
    private val originalKeyProvider = SecretCipher.keyProvider
    private val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val requests = mutableListOf<Request>()
    private var respond: (Request) -> Pair<Int, String> = { 500 to "{}" }
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        requests += request
        val (code, body) = respond(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test").body(body.toResponseBody()).build()
    }.build()
    private val auth by lazy { ChatGptAuth(preferences, http) { NOW } }

    @Before fun setUp() {
        val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        SecretCipher.keyProvider = { key }
        preferences.edit().clear().commit()
    }

    @After fun tearDown() { SecretCipher.keyProvider = originalKeyProvider }

    @Test fun `first sign in registers Axiom and later ones reuse the client`() {
        val first = auth.authorizationUrl(null, "http://127.0.0.1:1455/auth/callback", "s", "n", "c")
        assertEquals("dynamic_agent_client", first.queryParameter("client_id"))
        assertEquals("Axiom", first.queryParameter("agent_name_hint"))
        assertEquals("S256", first.queryParameter("code_challenge_method"))
        assertTrue(first.queryParameter("ext_agent_host_id")!!.startsWith("urn:uuid:"))
        assertTrue("chatgpt.tokens.use.direct" in first.queryParameter("scope")!!.split(' '))

        val again = auth.authorizationUrl(session(), "http://127.0.0.1:1455/auth/callback", "s", "n", "c")
        assertEquals("oaiapp_1", again.queryParameter("client_id"))
        assertNull(again.queryParameter("agent_name_hint"))
        assertNull(again.queryParameter("prompt"))
        val declined = auth.authorizationUrl(session().copy(scopes = "openid"), "http://127.0.0.1:1455/auth/callback", "s", "n", "c")
        assertEquals("consent", declined.queryParameter("prompt"))
        assertEquals(first.queryParameter("ext_agent_host_id"), again.queryParameter("ext_agent_host_id"))
    }

    @Test fun `tokens are never stored in plain text`() {
        auth.writeSession(session())
        assertFalse(preferences.all.values.any { "access-1" in it.toString() || "refresh-1" in it.toString() })
        assertEquals(session(), auth.readSession())
    }

    @Test fun `a valid token is reused and an expiring one is rotated`() = runBlocking {
        auth.writeSession(session())
        assertEquals("access-1", auth.accessToken())
        assertTrue(requests.isEmpty())

        auth.writeSession(session(expiresAt = NOW + 60_000))
        respond = { 200 to """{"access_token":"access-2","refresh_token":"refresh-2","expires_in":3600}""" }
        assertEquals("access-2", auth.accessToken())
        assertEquals("refresh-1", form(requests.single())["refresh_token"])
        val stored = auth.readSession()!!
        assertEquals("refresh-2", stored.refreshToken)
        assertTrue(stored.planEnabled)
    }

    @Test fun `concurrent requests refresh only once`() = runBlocking {
        auth.writeSession(session(expiresAt = NOW))
        respond = { Thread.sleep(50); 200 to """{"access_token":"access-2","refresh_token":"refresh-2","expires_in":3600}""" }
        val tokens = List(4) { async(Dispatchers.Default) { auth.accessToken() } }.map { it.await() }
        assertEquals(setOf("access-2"), tokens.toSet())
        assertEquals(1, requests.size)
    }

    @Test fun `a revoked refresh token signs out but keeps the registration`() = runBlocking {
        auth.writeSession(session(expiresAt = NOW))
        respond = { 400 to """{"error":"invalid_grant"}""" }
        assertEquals(AiErrorKind.SESSION_EXPIRED, failureOf { auth.accessToken() })
        assertNull(auth.readSession()!!.refreshToken)
        assertEquals("oaiapp_1", auth.readSession()!!.clientId)
    }

    @Test fun `a temporary refresh failure keeps the session`() = runBlocking {
        auth.writeSession(session(expiresAt = NOW))
        respond = { 503 to "" }
        assertEquals(AiErrorKind.UNAVAILABLE, failureOf { auth.accessToken() })
        assertEquals("refresh-1", auth.readSession()!!.refreshToken)
    }

    @Test fun `signing in without the plan permission does not allow requests`() = runBlocking {
        auth.writeSession(session(scopes = "openid email"))
        assertEquals(AiErrorKind.PLAN_NOT_ENABLED, failureOf { auth.accessToken() })
    }

    @Test fun `the identity token is checked`() = runBlocking {
        respond = { 200 to jwks() }
        val valid = idToken()
        assertEquals("user-1", auth.verifyIdToken(valid, "oaiapp_1", "nonce").getString("sub"))
        val tampered = valid.split('.').let { "${it[0]}.${encode("""{"sub":"other"}""".toByteArray())}.${it[2]}" }
        for ((token, client, nonce) in listOf(
            Triple(tampered, "oaiapp_1", "nonce"),
            Triple(valid, "oaiapp_other", "nonce"),
            Triple(valid, "oaiapp_1", "replayed"),
            Triple(idToken(expires = NOW / 1000 - 3600), "oaiapp_1", "nonce"),
            Triple(idToken(issuer = "https://example.com"), "oaiapp_1", "nonce"),
            Triple("not-a-token", "oaiapp_1", "nonce")
        )) assertEquals(AiErrorKind.GENERAL, failureOf { auth.verifyIdToken(token, client, nonce) })
    }

    @Test fun `a sign in cancelled during the token exchange is revoked and not saved`() {
        var nonce = ""
        respond = { request ->
            when {
                request.url.encodedPath.endsWith("/token") -> {
                    auth.cancelSignIn()
                    200 to JSONObject().put("access_token", "a").put("refresh_token", "r").put("id_token", idToken(nonce = nonce))
                        .put("scope", ChatGptAuth.PLAN_SCOPE).toString()
                }
                request.url.encodedPath.endsWith("jwks.json") -> 200 to jwks()
                else -> 200 to ""
            }
        }
        auth.signIn { url ->
            val query = url.toHttpUrl()
            nonce = query.queryParameter("nonce")!!
            val callback = "${query.queryParameter("redirect_uri")}?code=c&client_id=oaiapp_1&state=${query.queryParameter("state")}"
            kotlin.concurrent.thread { URL(callback).readText() }
        }
        val deadline = System.nanoTime() + 20_000_000_000
        while (requests.none { it.url.encodedPath.endsWith("/revoke") } && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals("r", form(requests.last())["token"])
        assertFalse(auth.hasRegistration)
        assertEquals(ChatGptAuthState.SignedOut, auth.state.value)
    }

    @Test fun `the callback server ignores requests with another state`() = runBlocking {
        LoopbackCallbackServer().use { server ->
            val result = async(Dispatchers.IO) { server.await("expected", 10_000) }
            assertEquals(404, get(server.redirectUri + "?state=forged&code=bad"))
            assertEquals(404, get(server.redirectUri.replace("/auth/callback", "/favicon.ico")))
            assertEquals(200, get(server.redirectUri + "?state=expected&code=a%2Bb&client_id=oaiapp_1"))
            assertEquals(mapOf("state" to "expected", "code" to "a+b", "client_id" to "oaiapp_1"), result.await())
        }
    }

    private suspend fun get(url: String): Int = kotlinx.coroutines.withContext(Dispatchers.IO) {
        (URL(url).openConnection() as HttpURLConnection).run { responseCode.also { disconnect() } }
    }

    private suspend fun failureOf(block: suspend () -> Unit): AiErrorKind? = try {
        block()
        fail("Expected a failure")
        null
    } catch (error: AiException) {
        error.kind
    }

    private fun session(
        expiresAt: Long = NOW + 3_600_000, scopes: String = "openid email chatgpt.tokens.use.direct"
    ) = ChatGptAuth.Session("oaiapp_1", "user-1", "a@example.com", "id-1", "access-1", "refresh-1", scopes, expiresAt)

    private fun jwks(): String {
        val key = rsa.public as RSAPublicKey
        return JSONObject().put(
            "keys", JSONArray().put(
                JSONObject().put("kty", "RSA").put("kid", "k1")
                    .put("n", encode(key.modulus.toByteArray())).put("e", encode(key.publicExponent.toByteArray()))
            )
        ).toString()
    }

    private fun idToken(expires: Long = NOW / 1000 + 3600, issuer: String = "https://auth.openai.com", nonce: String = "nonce"): String {
        val header = encode("""{"alg":"RS256","kid":"k1"}""".toByteArray())
        val claims = JSONObject().put("iss", issuer).put("aud", JSONArray().put("oaiapp_1")).put("sub", "user-1")
            .put("exp", expires).put("nonce", nonce).toString()
        val signed = "$header.${encode(claims.toByteArray())}"
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(rsa.private); update(signed.toByteArray()); sign() }
        return "$signed.${encode(signature)}"
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun form(request: Request): Map<String, String> =
        (request.body as FormBody).let { body -> (0 until body.size).associate { body.name(it) to body.value(it) } }

    private companion object { const val NOW = 1_800_000_000_000L }
}
