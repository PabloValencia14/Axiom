package org.readera.openreadera.data.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.readera.openreadera.data.security.getSecret
import org.readera.openreadera.data.security.putSecret
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ChatGptAccount(val email: String, val planEnabled: Boolean)

sealed interface ChatGptAuthState {
    data object SignedOut : ChatGptAuthState
    data object WaitingForBrowser : ChatGptAuthState
    data class SignedIn(val account: ChatGptAccount) : ChatGptAuthState
}

/**
 * "Sign in with ChatGPT" for open-source clients: PKCE, dynamic registration and a loopback callback.
 * See https://developers.openai.com/siwc/token-sharing-open-source/sign-in
 */
class ChatGptAuth internal constructor(
    private val preferences: SharedPreferences,
    private val httpClient: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionMutex = Mutex()
    private var signInJob: Job? = null

    private val _state = MutableStateFlow(stateOf(readSession()))
    val state: StateFlow<ChatGptAuthState> = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** Result of the last sign-in or sign-out attempt that the user should read. */
    val message: StateFlow<String?> = _message.asStateFlow()

    val isReady: Boolean
        get() = (state.value as? ChatGptAuthState.SignedIn)?.account?.planEnabled == true

    /** A previous sign-in is reused by default, so another account needs an explicit choice. */
    val hasRegistration: Boolean get() = preferences.contains(KEY_SESSION)

    /** Outlives the calling screen, because the browser covers it while the user signs in. */
    fun signIn(newAccount: Boolean = false, openBrowser: (String) -> Unit) {
        signInJob?.cancel()
        _message.value = null
        _state.value = ChatGptAuthState.WaitingForBrowser
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val session = authorize(newAccount, openBrowser)
                _message.value = if (session.planEnabled) null else {
                    "Has iniciado sesión, pero sin permitir que Axiom use tu plan. Vuelve a conectarlo y activa ese permiso."
                }
            } catch (error: AiException) {
                _message.value = error.message
            } catch (error: TokenEndpointException) {
                _message.value = "ChatGPT rechazó la autorización (${error.status}: ${error.code}). Vuelve a intentarlo."
            } catch (error: java.net.UnknownHostException) {
                val host = error.message?.substringAfter("host \"", "")?.substringBefore('"')
                    ?.takeIf(String::isNotBlank)
                _message.value = if (host == null) {
                    "No se pudo resolver el servidor de ChatGPT. Comprueba el DNS e inténtalo de nuevo."
                } else {
                    "No se pudo resolver el servidor $host. Comprueba el DNS e inténtalo de nuevo."
                }
            } catch (error: IOException) {
                _message.value = "No se pudo conectar con ChatGPT (${error.javaClass.simpleName}). Comprueba tu conexión e inténtalo de nuevo."
            } finally {
                if (signInJob === kotlin.coroutines.coroutineContext[Job]) _state.value = stateOf(readSession())
            }
        }
        signInJob = job
        job.start()
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        signInJob = null
        _state.value = stateOf(readSession())
    }

    suspend fun signOut() = withContext(NonCancellable + Dispatchers.IO) {
        sessionMutex.withLock {
            val session = readSession()
            val revoked = session?.refreshToken == null || revoke(session)
            // The issued client_id is kept so a later sign-in reuses this registration.
            session?.let { writeSession(it.withoutTokens()) }
            _message.value = if (revoked) null else {
                "Sesión cerrada en este dispositivo, pero OpenAI no confirmó la revocación. Puedes desconectar Axiom en los ajustes de ChatGPT."
            }
            _state.value = ChatGptAuthState.SignedOut
        }
    }

    /** Returns a valid access token. [rejected] is a token the API has just refused, so it is never returned again. */
    suspend fun accessToken(rejected: String? = null): String = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val session = readSession()
            if (session?.accessToken == null) {
                throw AiException(AiErrorKind.NOT_CONFIGURED, "Conecta tu cuenta de ChatGPT")
            }
            if (!session.planEnabled) throw AiException(AiErrorKind.PLAN_NOT_ENABLED, "El plan de ChatGPT no está activado")
            val fresh = session.expiresAt - now() > REFRESH_MARGIN_MS
            if (fresh && session.accessToken != rejected) return@withLock session.accessToken
            // The refresh token rotates: losing the replacement would end the session.
            withContext(NonCancellable) { refresh(session) }
        }
    }

    private suspend fun authorize(newAccount: Boolean, openBrowser: (String) -> Unit): Session = withContext(Dispatchers.IO) {
        val attempt = currentCoroutineContext()
        val known = readSession().takeUnless { newAccount }
        val verifier = randomToken()
        val state = randomToken()
        val nonce = randomToken()
        LoopbackCallbackServer().use { server ->
            val url = authorizationUrl(known, server.redirectUri, state, nonce, challengeFor(verifier))
            withContext(Dispatchers.Main) {
                try {
                    openBrowser(url.toString())
                } catch (error: RuntimeException) {
                    throw AiException(AiErrorKind.GENERAL, "No se encontró un navegador para iniciar sesión.", error)
                }
            }
            val callback = server.await(state, SIGN_IN_TIMEOUT_MS)
            callback["error"]?.let { code ->
                throw AiException(
                    AiErrorKind.GENERAL,
                    if (code == "access_denied") "Has cancelado el acceso a ChatGPT." else "ChatGPT rechazó el inicio de sesión ($code)."
                )
            }
            val returnedClient = callback["client_id"]
            if (known != null && returnedClient != null && returnedClient != known.clientId) {
                throw AiException(AiErrorKind.GENERAL, "ChatGPT devolvió una cuenta distinta. Usa «Conectar otra cuenta».")
            }
            val clientId = known?.clientId ?: returnedClient
                ?: throw AiException(AiErrorKind.GENERAL, "ChatGPT no completó el registro de Axiom. Inténtalo de nuevo.")
            val code = callback["code"]
                ?: throw AiException(AiErrorKind.GENERAL, "ChatGPT no devolvió el código de acceso.")
            // Some Android devices restrict DNS while the browser is in front.
            kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                val process = android.app.ActivityManager.RunningAppProcessInfo()
                while (true) {
                    android.app.ActivityManager.getMyMemoryState(process)
                    if (process.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) break
                    kotlinx.coroutines.delay(200)
                }
            }
            attempt.ensureActive()
            sessionMutex.withLock {
                withContext(NonCancellable) {
                    val response = tokenRequest(
                        FormBody.Builder()
                            .add("grant_type", "authorization_code")
                            .add("client_id", clientId)
                            .add("code", code)
                            .add("code_verifier", verifier)
                            .add("redirect_uri", server.redirectUri)
                            .add("resource", RESOURCE)
                            .build()
                    )
                    val idToken = response.optString("id_token")
                    val claims = verifyIdToken(idToken, clientId, nonce)
                    if (known != null && known.subject != claims.getString("sub")) {
                        throw AiException(AiErrorKind.GENERAL, "Has entrado con otra cuenta. Usa «Conectar otra cuenta».")
                    }
                    val session = Session(
                        clientId = clientId,
                        subject = claims.getString("sub"),
                        email = claims.optString("email"),
                        idToken = idToken,
                        accessToken = response.getString("access_token"),
                        refreshToken = response.optString("refresh_token").ifEmpty { null },
                        scopes = response.optString("scope"),
                        expiresAt = now() + response.optLong("expires_in", 3600) * 1000
                    )
                    // On the main thread, like cancelSignIn, so a cancelled attempt can never be saved.
                    val saved = withContext(Dispatchers.Main) { attempt.isActive.also { if (it) writeSession(session) } }
                    if (!saved) {
                        if (session.refreshToken != null) revoke(session)
                        attempt.ensureActive()
                    }
                    session
                }
            }
        }
    }

    internal fun authorizationUrl(
        known: Session?, redirectUri: String, state: String, nonce: String, challenge: String
    ): HttpUrl = AUTHORIZE_URL.toHttpUrl().newBuilder().apply {
        addQueryParameter("client_id", known?.clientId ?: "dynamic_agent_client")
        if (known == null) addQueryParameter("agent_name_hint", APP_NAME)
        addQueryParameter("ext_agent_host_id", hostId())
        known?.idToken?.let { addQueryParameter("id_token_hint", it) }
        known?.email?.takeIf(String::isNotEmpty)?.let { addQueryParameter("login_hint", it) }
        // A returning sign-in skips the consent screen, so a declined plan permission must be asked for again.
        if (known != null && !known.planEnabled) addQueryParameter("prompt", "consent")
        addQueryParameter("response_type", "code")
        addQueryParameter("redirect_uri", redirectUri)
        addQueryParameter("scope", "openid profile email offline_access resource.invoke $PLAN_SCOPE")
        addQueryParameter("resource", RESOURCE)
        addQueryParameter("state", state)
        addQueryParameter("nonce", nonce)
        addQueryParameter("code_challenge_method", "S256")
        addQueryParameter("code_challenge", challenge)
    }.build()

    private suspend fun refresh(session: Session): String {
        val refreshToken = session.refreshToken ?: throw expire(session)
        val response = try {
            tokenRequest(
                FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("client_id", session.clientId)
                    .add("refresh_token", refreshToken)
                    .add("resource", RESOURCE)
                    .build()
            )
        } catch (error: TokenEndpointException) {
            if (error.code in TERMINAL_REFRESH_ERRORS) throw expire(session)
            throw AiException(AiErrorKind.UNAVAILABLE, "ChatGPT no pudo renovar la sesión", error)
        }
        val renewed = session.copy(
            accessToken = response.getString("access_token"),
            refreshToken = response.optString("refresh_token").ifEmpty { refreshToken },
            idToken = response.optString("id_token").ifEmpty { session.idToken },
            scopes = response.optString("scope").ifEmpty { session.scopes },
            expiresAt = now() + response.optLong("expires_in", 3600) * 1000
        )
        writeSession(renewed)
        return requireNotNull(renewed.accessToken)
    }

    private fun expire(session: Session): AiException {
        writeSession(session.withoutTokens())
        _state.value = ChatGptAuthState.SignedOut
        return AiException(AiErrorKind.SESSION_EXPIRED, "La sesión de ChatGPT ha caducado")
    }

    private suspend fun tokenRequest(form: FormBody): JSONObject {
        val request = Request.Builder().url(TOKEN_URL).post(form).build()
        return httpClient.newCall(request).executeCancellable { response ->
            val body = response.readTextLimited(MAX_AUTH_RESPONSE_BYTES)
            val json = try { JSONObject(body) } catch (_: JSONException) { JSONObject() }
            if (!response.isSuccessful) throw TokenEndpointException(response.code, errorCode(json))
            if (json.optString("access_token").isEmpty()) throw TokenEndpointException(response.code, "missing_access_token")
            json
        }
    }

    private suspend fun revoke(session: Session): Boolean {
        val form = FormBody.Builder()
            .add("token", requireNotNull(session.refreshToken))
            .add("token_type_hint", "refresh_token")
            .add("client_id", session.clientId)
            .build()
        repeat(2) {
            try {
                val code = httpClient.newCall(Request.Builder().url(REVOKE_URL).post(form).build())
                    .executeCancellable { it.code }
                if (code == 200) return true
                if (code < 500) return false
            } catch (_: IOException) {
                // Retried once; the caller tells the user when revocation is not confirmed.
            }
        }
        return false
    }

    internal suspend fun verifyIdToken(token: String, clientId: String, nonce: String): JSONObject {
        fun invalid(): Nothing = throw AiException(AiErrorKind.GENERAL, "No se pudo verificar la identidad devuelta por ChatGPT.")
        val parts = token.split('.')
        if (parts.size != 3) invalid()
        try {
            val header = JSONObject(String(decodeUrl(parts[0])))
            if (header.optString("alg") != "RS256") invalid()
            val keys = httpClient.newCall(Request.Builder().url(JWKS_URL).build()).executeCancellable { response ->
                if (!response.isSuccessful) throw IOException("JWKS request failed (${response.code})")
                JSONObject(response.readTextLimited(MAX_AUTH_RESPONSE_BYTES)).getJSONArray("keys")
            }
            val jwk = (0 until keys.length()).map(keys::getJSONObject)
                .firstOrNull { it.optString("kid") == header.optString("kid") && it.optString("kty") == "RSA" } ?: invalid()
            val key = KeyFactory.getInstance("RSA").generatePublic(
                RSAPublicKeySpec(BigInteger(1, decodeUrl(jwk.getString("n"))), BigInteger(1, decodeUrl(jwk.getString("e"))))
            )
            val verified = Signature.getInstance("SHA256withRSA").run {
                initVerify(key)
                update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
                verify(decodeUrl(parts[2]))
            }
            val claims = JSONObject(String(decodeUrl(parts[1])))
            val audience = claims.optJSONArray("aud")?.let { array -> (0 until array.length()).map(array::getString) }
                ?: listOf(claims.optString("aud"))
            val valid = verified &&
                claims.optString("iss").trimEnd('/') == ISSUER &&
                clientId in audience &&
                claims.optLong("exp") * 1000 > now() - CLOCK_SKEW_MS &&
                claims.optString("nonce") == nonce &&
                claims.optString("sub").isNotEmpty()
            if (!valid) invalid()
            return claims
        } catch (_: JSONException) {
            invalid()
        } catch (_: IllegalArgumentException) {
            invalid()
        } catch (_: java.security.GeneralSecurityException) {
            invalid()
        }
    }

    private fun hostId(): String = preferences.getString(KEY_HOST_ID, null)
        ?: "urn:uuid:${UUID.randomUUID()}".also { preferences.edit().putString(KEY_HOST_ID, it).commit() }

    internal fun readSession(): Session? = preferences.getSecret(KEY_SESSION)?.let { stored ->
        runCatching { Session.fromJson(JSONObject(stored)) }.getOrNull()
    }

    internal fun writeSession(session: Session) {
        val saved = preferences.edit().putSecret(KEY_SESSION, session.toJson().toString()).commit()
        if (!saved) throw AiException(AiErrorKind.GENERAL, "No se pudo guardar la sesión de ChatGPT")
    }

    private fun stateOf(session: Session?): ChatGptAuthState =
        if (session?.accessToken == null) ChatGptAuthState.SignedOut
        else ChatGptAuthState.SignedIn(ChatGptAccount(session.email, session.planEnabled))

    internal data class Session(
        val clientId: String,
        val subject: String,
        val email: String,
        val idToken: String?,
        val accessToken: String?,
        val refreshToken: String?,
        val scopes: String,
        val expiresAt: Long
    ) {
        val planEnabled: Boolean get() = PLAN_SCOPE in scopes.split(' ')

        fun withoutTokens() = copy(idToken = null, accessToken = null, refreshToken = null, expiresAt = 0)

        fun toJson(): JSONObject = JSONObject()
            .put("client_id", clientId).put("sub", subject).put("email", email)
            .putOpt("id_token", idToken).putOpt("access_token", accessToken).putOpt("refresh_token", refreshToken)
            .put("scope", scopes).put("expires_at", expiresAt)

        companion object {
            fun fromJson(json: JSONObject) = Session(
                clientId = json.getString("client_id"),
                subject = json.getString("sub"),
                email = json.optString("email"),
                idToken = json.optString("id_token").ifEmpty { null },
                accessToken = json.optString("access_token").ifEmpty { null },
                refreshToken = json.optString("refresh_token").ifEmpty { null },
                scopes = json.optString("scope"),
                expiresAt = json.optLong("expires_at")
            )
        }
    }

    private class TokenEndpointException(val status: Int, val code: String) :
        IOException("Token endpoint returned $status ($code)")

    companion object {
        const val USAGE_SETTINGS_URL = "https://chatgpt.com/#settings/Usage"
        internal const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
        private const val APP_NAME = "Axiom"
        private const val ISSUER = "https://auth.openai.com"
        private const val AUTHORIZE_URL = "$ISSUER/api/accounts/authorize"
        private const val TOKEN_URL = "$ISSUER/api/accounts/oauth/token"
        private const val REVOKE_URL = "$ISSUER/api/accounts/oauth/revoke"
        private const val JWKS_URL = "$ISSUER/.well-known/jwks.json"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val PREFERENCES = "openreadera_chatgpt"
        private const val KEY_SESSION = "session"
        private const val KEY_HOST_ID = "host_id"
        private const val REFRESH_MARGIN_MS = 5L * 60 * 1000
        private const val CLOCK_SKEW_MS = 5L * 60 * 1000
        private const val SIGN_IN_TIMEOUT_MS = 10L * 60 * 1000
        private const val MAX_AUTH_RESPONSE_BYTES = 256L * 1024
        private val TERMINAL_REFRESH_ERRORS = setOf(
            "invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired",
            "refresh_token_invalidated", "refresh_token_reused"
        )

        @Volatile private var instance: ChatGptAuth? = null

        fun get(context: Context): ChatGptAuth = instance ?: synchronized(this) {
            instance ?: ChatGptAuth(
                context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
                OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .callTimeout(45, TimeUnit.SECONDS)
                    .build()
            ).also { instance = it }
        }

        internal fun challengeFor(verifier: String): String =
            encodeUrl(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        private fun randomToken(): String = encodeUrl(ByteArray(32).also(SecureRandom()::nextBytes))

        private fun encodeUrl(bytes: ByteArray): String =
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        private fun decodeUrl(value: String): ByteArray = Base64.decode(value, Base64.URL_SAFE)

        /** The endpoint answers either OAuth's `error: "code"` or OpenAI's `error: { code }`. */
        private fun errorCode(json: JSONObject): String =
            json.optJSONObject("error")?.optString("code") ?: json.optString("error").ifEmpty { json.optString("code") }
    }
}
