package org.readera.openreadera.zlib

import android.content.Context
import android.content.SharedPreferences
import org.readera.openreadera.catalog.CatalogDownloader
import org.readera.openreadera.catalog.CatalogRequestExecutor
import org.readera.openreadera.catalog.CatalogUrlSecurity
import org.readera.openreadera.core.io.TransferLimits
import org.readera.openreadera.core.io.readBoundedText
import org.readera.openreadera.data.security.encryptLegacySecrets
import org.readera.openreadera.data.security.getSecret
import org.readera.openreadera.data.security.putSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.readera.openreadera.catalog.CatalogSource
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class ZLibraryClient internal constructor(private val context: Context, http: OkHttpClient) {
    constructor(context: Context) : this(context, OkHttpClient())

    private val prefs: SharedPreferences =
        context.getSharedPreferences("zlibrary_prefs", Context.MODE_PRIVATE)
            .also { it.encryptLegacySecrets("remix_userid", "remix_userkey", "saved_cookies") }

    companion object {
        const val DEFAULT_MIRROR = "https://singlelogin.rs"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Xiaomi Pad 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    }

    init {
        // Sanitize legacy fake credentials from scam/broken mirrors (e.g. z-lib.id)
        val savedKey = prefs.getSecret("remix_userkey")
        val savedId = prefs.getSecret("remix_userid")
        val savedMirror = prefs.getString("custom_mirror", null)
        if (savedKey?.startsWith("web_session_") == true ||
            savedId?.startsWith("zuser_") == true ||
            savedMirror?.contains("z-lib.id") == true
        ) {
            prefs.edit()
                .remove("remix_userkey")
                .remove("remix_userid")
                .remove("saved_cookies")
                .putString("custom_mirror", DEFAULT_MIRROR)
                .apply()
        }
        if (savedMirror != null && normalizeMirror(savedMirror) == null) {
            prefs.edit().putString("custom_mirror", DEFAULT_MIRROR).apply()
        }
    }

    fun isValidMirror(value: String) = normalizeMirror(value) != null

    private fun normalizeMirror(value: String): String? {
        val candidate = value.trim().let {
            if (it.startsWith("https://", ignoreCase = true)) it
            else if (it.contains("://")) return null
            else "https://$it"
        }
        val url = candidate.toHttpUrlOrNull() ?: return null
        val authority = candidate.substringAfter("://").substringBefore('/')
        if (url.scheme != "https" || url.host.isBlank() || '@' in authority ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.encodedQuery != null || url.encodedFragment != null ||
            url.encodedPath !in listOf("", "/")
        ) return null
        if (url.host.contains("z-lib.id")) return null
        return url.newBuilder().encodedPath("/").build().toString().trimEnd('/')
    }

    private val client = http.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val base = mirror.toHttpUrlOrNull()
            val same = base != null && request.url.isHttps && request.url.host == base.host && request.url.port == base.port
            if (same) chain.proceed(request)
            else {
                if (request.method != "GET" && request.method != "HEAD") throw java.io.IOException("Destino no permitido")
                chain.proceed(request.newBuilder().removeHeader("Cookie").removeHeader("remix-userid")
                    .removeHeader("remix-userkey").removeHeader("Authorization").build())
            }
        }
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    var mirror: String
        get() = normalizeMirror(prefs.getString("custom_mirror", null) ?: DEFAULT_MIRROR) ?: DEFAULT_MIRROR
        set(value) {
            val next = normalizeMirror(value) ?: return
            if (next != mirror) {
                logout()
                prefs.edit().putString("custom_mirror", next).apply()
            }
        }

    val isLoggedIn: Boolean
        get() {
            val key = getRemixUserKey()
            return !key.isNullOrBlank() && !key.startsWith("web_session_")
        }

    fun getRemixUserId(): String? = prefs.getSecret("remix_userid")?.takeIf { !it.startsWith("zuser_") }
    fun getRemixUserKey(): String? = prefs.getSecret("remix_userkey")?.takeIf { !it.startsWith("web_session_") }
    fun getUserEmail(): String? = prefs.getString("user_email", null)
    fun getUserName(): String? = prefs.getString("user_name", null)
    fun getDownloadsToday(): Int = prefs.getInt("downloads_today", 0)
    fun getDownloadsLimit(): Int = prefs.getInt("downloads_limit", 10)

    fun getSavedCookies(): String? = prefs.getSecret("saved_cookies")

    fun logout() {
        val origin = mirror
        prefs.edit().clear().putString("custom_mirror", origin).apply()

    }

    /**
     * Authenticates against the official Z-Library eAPI (/eapi/user/login)
     */
    suspend fun login(email: String, pass: String): Result<ZLibProfile> = withContext(Dispatchers.IO) {
        try {
            val formBody = loginForm(email, pass)

            val request = Request.Builder()
                .url("$mirror/eapi/user/login")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .post(formBody)
                .build()

            val response = client.newCall(request).execute()
            val body = response.use { it.body?.string() }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (!response.isSuccessful || json == null || (json.optInt("success", 0) != 1 && !json.optBoolean("success", false))) {
                return@withContext Result.failure(IOException(loginFailureMessage(response.code, json)))
            }
            run {
                val user = json.optJSONObject("user") ?: JSONObject()
                val id = if (user.has("id")) user.get("id").toString() else (user.optString("remix_userid", ""))
                val remixKey = user.optString("remix_userkey", "")
                val remixId = if (user.has("remix_userid")) user.get("remix_userid").toString() else id
                val name = user.optString("name", email.substringBefore('@'))
                val dlToday = user.optInt("downloads_today", 0)
                val dlLimit = user.optInt("downloads_limit", 10)

                val cookieJar = mutableMapOf<String, String>()
                response.headers("Set-Cookie").forEach { cookieHeader ->
                    val cookie = cookieHeader.substringBefore(';')
                    val k = cookie.substringBefore('=')
                    val v = cookie.substringAfter('=')
                    if (k.isNotBlank()) cookieJar[k] = v
                }
                if (remixKey.isNotBlank()) cookieJar["remix_userkey"] = remixKey
                if (remixId.isNotBlank()) cookieJar["remix_userid"] = remixId

                if (cookieJar["remix_userkey"].isNullOrBlank() || cookieJar["remix_userid"].isNullOrBlank())
                    return@withContext Result.failure(Exception("El servidor no devolvió una sesión válida."))
                val cookieStr = cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" }
                prefs.edit().putSecret("saved_cookies", cookieStr).apply()

                val profile = ZLibProfile(
                    id = cookieJar.getValue("remix_userid"),
                    email = user.optString("email", email),
                    name = name,
                    remixUserkey = cookieJar.getValue("remix_userkey"),
                    downloadsToday = dlToday,
                    downloadsLimit = dlLimit
                )
                saveProfile(profile)
                Result.success(profile)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: java.io.InterruptedIOException) {
            Result.failure(IOException("El servidor tardó demasiado en responder. Prueba de nuevo."))
        } catch (_: Exception) {
            Result.failure(IOException("No se pudo completar el acceso. Comprueba la conexión y el servidor."))
        }
    }

    /**
     * Authenticates with user-supplied remix cookies/tokens, validating against /eapi/user/profile
     */
    suspend fun loginWithToken(userId: String, userKey: String): Result<ZLibProfile> = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanId = userId.trim()

        if (cleanKey.isBlank()) {
            return@withContext Result.failure(Exception("La clave remix_userkey no puede estar vacía"))
        }

        try {
            val reqBuilder = Request.Builder()
                .url("$mirror/eapi/user/profile")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("remix-userid", cleanId)
                .header("remix-userkey", cleanKey)
                .header("Cookie", "remix_userid=$cleanId; remix_userkey=$cleanKey")

            val resp = client.newCall(reqBuilder.build()).execute()
            val body = resp.body?.string() ?: ""

            if (resp.isSuccessful && body.trimStart().startsWith("{")) {
                val json = JSONObject(body)
                val success = json.optInt("success", 0) == 1 || json.optBoolean("success", false)
                if (success) {
                    val user = json.optJSONObject("user")
                        ?: return@withContext Result.failure(Exception("El servidor no devolvió un perfil."))
                    if (user.optString("id").isBlank() || (cleanId.isNotBlank() && user.optString("id") != cleanId))
                        return@withContext Result.failure(Exception("El perfil no coincide con la sesión."))
                    val id = if (user.has("id")) user.get("id").toString() else cleanId
                    val name = user.optString("name", "Usuario Z-Lib")
                    val email = user.optString("email", "usuario_${cleanId.take(8)}@zlib")
                    val dlToday = user.optInt("downloads_today", 0)
                    val dlLimit = user.optInt("downloads_limit", 10)

                    val cookieStr = "remix_userid=$cleanId; remix_userkey=$cleanKey"
                    prefs.edit().putSecret("saved_cookies", cookieStr).apply()

                    val profile = ZLibProfile(
                        id = cleanId.ifBlank { id },
                        email = email,
                        name = name,
                        remixUserkey = cleanKey,
                        downloadsToday = dlToday,
                        downloadsLimit = dlLimit
                    )
                    saveProfile(profile)
                    return@withContext Result.success(profile)
                } else {
                    val error = json.optString("error", "Token o credenciales no válidos")
                    return@withContext Result.failure(Exception("Token rechazado por Z-Library: $error"))
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { return@withContext Result.failure(java.io.IOException("No se pudo consultar el perfil.")) }
        Result.failure(java.io.IOException("El servidor no ha confirmado la sesión."))
    }

    private fun saveProfile(profile: ZLibProfile) {
        prefs.edit()
            .putSecret("remix_userid", profile.id)
            .putSecret("remix_userkey", profile.remixUserkey)
            .putString("user_email", profile.email)
            .putString("user_name", profile.name)
            .putInt("downloads_today", profile.downloadsToday)
            .putInt("downloads_limit", profile.downloadsLimit)
            .apply()
    }

    /**
     * Searches books via the official Z-Library eAPI (/eapi/book/search or /eapi/book/most-popular)
     */
    suspend fun searchBooks(
        query: String,
        extension: String? = null,
        language: String? = null
    ): List<ZLibBook> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ZLibBook>()
        val cleanQuery = query.trim()

        var failure: Exception? = null
        try {
            val formBuilder = FormBody.Builder()
            val url = if (cleanQuery.isBlank()) {
                "$mirror/eapi/book/most-popular"
            } else {
                formBuilder.add("message", cleanQuery)
                if (!extension.isNullOrBlank() && !extension.equals("Todos", true)) {
                    formBuilder.add("extensions[0]", extension.lowercase())
                }
                val cleanLang = when {
                    language.isNullOrBlank() || language.equals("Todos", true) || language.contains("Todos los idiomas", true) -> null
                    language.contains("Español", true) || language.equals("Spanish", true) || language.equals("es", true) -> "spanish"
                    language.contains("Inglés", true) || language.equals("English", true) || language.equals("en", true) -> "english"
                    else -> language.lowercase().trim()
                }
                if (!cleanLang.isNullOrBlank()) {
                    formBuilder.add("languages[0]", cleanLang)
                }
                formBuilder.add("limit", "50")
                "$mirror/eapi/book/search"
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")

            val userId = getRemixUserId()
            val userKey = getRemixUserKey()
            if (!userId.isNullOrBlank()) reqBuilder.header("remix-userid", userId)
            if (!userKey.isNullOrBlank()) reqBuilder.header("remix-userkey", userKey)
            if (!userId.isNullOrBlank() || !userKey.isNullOrBlank()) {
                val c = "remix_userid=${userId ?: ""}; remix_userkey=${userKey ?: ""}"
                reqBuilder.header("Cookie", c)
            }

            if (cleanQuery.isNotBlank()) {
                reqBuilder.post(formBuilder.build())
            }

            val resp = client.newCall(reqBuilder.build()).execute()
            val respBody = resp.body?.string() ?: ""

            if (resp.code == 400 && respBody.contains("Access denied", true)) throw CatalogAccessDenied()
            if (!resp.isSuccessful) throw org.readera.openreadera.catalog.CatalogHttpFailure(resp.code)
            if (!respBody.trimStart().startsWith("{")) throw java.io.IOException("Respuesta no válida")
            run {
                val json = JSONObject(respBody)
                if (json.optInt("success", 0) != 1 && !json.optBoolean("success", false)) throw java.io.IOException("Consulta rechazada")
                run {
                    val booksArray = json.optJSONArray("books")
                    if (booksArray != null) {
                        for (i in 0 until booksArray.length()) {
                            val b = booksArray.getJSONObject(i)
                            val id = b.get("id").toString()
                            val hash = b.optString("hash", "")
                            val title = b.optString("title", "Sin título").trim()
                            val author = b.optString("author", "Autor desconocido").trim()
                            val year = if (b.has("year") && !b.isNull("year")) b.get("year").toString() else ""
                            val lang = b.optString("language", "")
                            val ext = b.optString("extension", "EPUB").uppercase()
                            val filesize = b.optString("filesizeString", "")
                            val cover = b.optString("cover", "").takeIf { it.isNotBlank() }
                            val publisher = b.optString("publisher", "").takeIf { it.isNotBlank() }
                            val desc = b.optString("description", "").takeIf { it.isNotBlank() }
                            val dlUrl = "$mirror/eapi/book/$id/$hash/file"

                            results.add(
                                ZLibBook(
                                    id = id,
                                    hash = hash,
                                    title = title,
                                    author = author.ifBlank { "Autor desconocido" },
                                    publisher = publisher,
                                    year = year,
                                    language = lang,
                                    extension = ext,
                                    filesize = filesize,
                                    coverUrl = cover,
                                    downloadUrl = dlUrl,
                                    description = desc,
                                    source = CatalogSource.Z_LIBRARY
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            failure = e
        }

        // If eAPI returned results, return them
        if (results.isNotEmpty()) {
            return@withContext results
        }

        // Fallback: Try HTML scraper for custom mirrors
        try {
            results.addAll(scrapeHtmlSearch(cleanQuery, extension, language))
        } catch (error: Exception) {
            if (error is CatalogAccessDenied || failure !is CatalogAccessDenied) throw error
            throw failure
        }
        if (results.isEmpty()) failure?.let { throw it }

        results
    }

    private fun scrapeHtmlSearch(
        query: String,
        extension: String?,
        language: String?
    ): List<ZLibBook> {
        val list = mutableListOf<ZLibBook>()
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val urlBuilder = StringBuilder("$mirror/s/?q=$encodedQuery")
            if (!extension.isNullOrBlank() && !extension.equals("Todos", true)) {
                urlBuilder.append("&extensions%5B%5D=").append(extension.lowercase())
            }
            val cleanLang = when {
                language.isNullOrBlank() || language.equals("Todos", true) || language.contains("Todos los idiomas", true) -> null
                language.contains("Español", true) || language.equals("Spanish", true) || language.equals("es", true) -> "spanish"
                language.contains("Inglés", true) || language.equals("English", true) || language.equals("en", true) -> "english"
                else -> language.lowercase().trim()
            }
            if (!cleanLang.isNullOrBlank()) {
                urlBuilder.append("&languages%5B%5D=").append(cleanLang)
            }

            val requestBuilder = Request.Builder()
                .url(urlBuilder.toString())
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")

            getRemixUserId()?.let { requestBuilder.header("remix-userid", it) }
            getRemixUserKey()?.let { requestBuilder.header("remix-userkey", it) }

            val response = client.newCall(requestBuilder.build()).execute()
            val html = response.use { it.body?.string() }.orEmpty()
            if (response.code in listOf(401, 403) || html.contains("Checking your browser", true)) throw CatalogAccessDenied()
            if (!response.isSuccessful) throw org.readera.openreadera.catalog.CatalogHttpFailure(response.code)

            val items = html.split(Regex("<div[^>]*class=\"[^\"]*resItemBox"))
            for (i in 1 until items.size) {
                val itemContent = items[i]
                val idMatcher = Pattern.compile("data-book_id=\"([^\"]+)\"").matcher(itemContent)
                val bookId = if (idMatcher.find()) idMatcher.group(1) ?: "" else ""
                if (bookId.isBlank()) continue

                val titleMatcher = Pattern.compile("<h3[^>]*itemprop=\"name\"[^>]*>\\s*<a[^>]*>([^<]+)</a>", Pattern.DOTALL).matcher(itemContent)
                val title = if (titleMatcher.find()) {
                    titleMatcher.group(1)?.trim() ?: "Sin título"
                } else {
                    val altTitle = Pattern.compile("<a[^>]*href=\"/book/[^\"]+\"[^>]*>([^<]+)</a>").matcher(itemContent)
                    if (altTitle.find()) altTitle.group(1)?.trim() ?: "Sin título" else "Sin título"
                }

                val authorMatcher = Pattern.compile("<div[^>]*class=\"authors\"[^>]*>\\s*<a[^>]*>([^<]+)</a>", Pattern.DOTALL).matcher(itemContent)
                val author = if (authorMatcher.find()) authorMatcher.group(1)?.trim() ?: "Desconocido" else "Desconocido"

                val publisherMatcher = Pattern.compile("itemprop=\"publisher\"[^>]*>([^<]+)</a>", Pattern.DOTALL).matcher(itemContent)
                val publisher = if (publisherMatcher.find()) publisherMatcher.group(1)?.trim() else null

                val coverMatcher = Pattern.compile("data-src=\"([^\"]+)\"", Pattern.DOTALL).matcher(itemContent)
                val cover = if (coverMatcher.find()) coverMatcher.group(1) else null

                val yearMatcher = Pattern.compile("property_year\"[^>]*>.*?<div class=\"property_value[^\"]*\">([^<]+)</div>", Pattern.DOTALL).matcher(itemContent)
                val year = if (yearMatcher.find()) yearMatcher.group(1)?.trim() ?: "" else ""

                val langMatcher = Pattern.compile("property_language\"[^>]*>.*?<div class=\"property_value[^\"]*\">([^<]+)</div>", Pattern.DOTALL).matcher(itemContent)
                val lang = if (langMatcher.find()) langMatcher.group(1)?.trim() ?: "" else ""

                val fileMatcher = Pattern.compile("property__file\"[^>]*>.*?<div class=\"property_value[^\"]*\">([^<]+)</div>", Pattern.DOTALL).matcher(itemContent)
                val fileType = if (fileMatcher.find()) fileMatcher.group(1)?.trim() ?: "EPUB" else "EPUB"

                list.add(
                    ZLibBook(
                        id = bookId,
                        title = title,
                        author = author,
                        publisher = publisher,
                        year = year,
                        language = lang,
                        extension = fileType.uppercase(),
                        coverUrl = cover,
                        downloadUrl = "$mirror/book/$bookId",
                        source = CatalogSource.Z_LIBRARY
                    )
                )
            }
        } catch (error: Exception) { throw error }
        return list
    }

    /**
     * Downloads a book directly using the official eAPI endpoint (/eapi/book/{id}/{hash}/file)
     */
    suspend fun downloadBook(
        book: ZLibBook,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            // Determine download URL
            var directUrl = book.downloadUrl
            var hash = book.hash

            if (directUrl.isNullOrBlank() || (!directUrl.startsWith("http") && !directUrl.contains("/eapi/book/"))) {
                if (hash.isNotBlank()) {
                    directUrl = "$mirror/eapi/book/${book.id}/$hash/file"
                } else {
                    // Try to resolve hash via search
                    val found = searchBooks(book.title).find { it.id == book.id }
                    if (found != null && found.hash.isNotBlank()) {
                        hash = found.hash
                        directUrl = "$mirror/eapi/book/${book.id}/$hash/file"
                    } else {
                        directUrl = "$mirror/book/${book.id}"
                    }
                }
            }

            val userId = getRemixUserId()
            val userKey = getRemixUserKey()

            // If it's a web page URL instead of eAPI (e.g. from an HTML mirror)
            if (directUrl.contains("/book/") && !directUrl.contains("/eapi/book/")) {
                try {
                    val reqBuilder = Request.Builder()
                        .url(directUrl)
                        .header("User-Agent", USER_AGENT)
                    if (!userId.isNullOrBlank()) reqBuilder.header("remix-userid", userId)
                    if (!userKey.isNullOrBlank()) reqBuilder.header("remix-userkey", userKey)
                    val c = "remix_userid=${userId ?: ""}; remix_userkey=${userKey ?: ""}"
                    reqBuilder.header("Cookie", c)

                    val resp = client.newCall(reqBuilder.build()).execute()
                    val html = resp.body?.string() ?: ""

                    val dlBtn = Pattern.compile("class=\"[^\"]*dlButton[^\"]*\"[^>]*href=\"([^\"]+)\"").matcher(html)
                    if (dlBtn.find()) {
                        val href = dlBtn.group(1) ?: ""
                        if (href.contains("/login", ignoreCase = true) || href == "/login") {
                            return@withContext Result.failure(
                                Exception("Z-Library requiere iniciar sesión en 'Cuenta' para descargar '${book.title}'.")
                            )
                        }
                        directUrl = if (href.startsWith("http")) href else "$mirror$href"
                    }
                } catch (e: Exception) {
                    return@withContext Result.failure(
                        Exception("No se pudo resolver el enlace de descarga: ${e.localizedMessage}")
                    )
                }
            }

            val origin = CatalogUrlSecurity.checkedUrl(mirror)
            val executor = CatalogRequestExecutor(client)
            CatalogDownloader(context, client).downloadUsing(book.copy(downloadUrl = directUrl), onProgress) { request ->
                val headers = request.newBuilder().header("User-Agent", USER_AGENT)
                if (request.url.host == origin.host && request.url.port == origin.port) {
                    if (!userId.isNullOrBlank()) headers.header("remix-userid", userId)
                    if (!userKey.isNullOrBlank()) headers.header("remix-userkey", userKey)
                    val cookies = getSavedCookies().orEmpty().ifBlank {
                        if (userId != null && userKey != null) "remix_userid=$userId; remix_userkey=$userKey" else ""
                    }
                    if (cookies.isNotBlank()) headers.header("Cookie", cookies)
                }
                resolveZLibraryFile(headers.build(), executor::execute)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

internal class CatalogAccessDenied : java.io.IOException("Acceso denegado")

internal fun loginForm(email: String, password: String): FormBody = FormBody.Builder()
    .add("email", email.trim())
    .add("password", password)
    .build()

internal fun loginFailureMessage(status: Int, json: JSONObject?): String {
    val reason = listOf("error", "message", "error_description").joinToString(" ") {
        json?.optString(it).orEmpty().lowercase()
    }
    return when {
        status == 429 || "too many" in reason || "rate limit" in reason ->
            "Demasiados intentos. Espera antes de volver a iniciar sesión."
        "captcha" in reason || "verification" in reason || "2fa" in reason || "two-factor" in reason ->
            "Z-Library exige una verificación adicional. Si tienes un token válido, usa la pestaña Token."
        "access denied" in reason || status == 403 ->
            "El servidor ha denegado el acceso a la API. Comprueba el servidor configurado."
        "incorrect email or password" in reason || "invalid credentials" in reason ||
            "wrong password" in reason || "incorrect password" in reason || status == 401 ->
            "Z-Library no acepta el correo o la contraseña. Revisa ambos campos y el servidor seleccionado."
        "invalid email" in reason -> "Z-Library no reconoce el formato del correo."
        "blocked" in reason || "suspended" in reason -> "Z-Library indica que el acceso está bloqueado."
        status == 400 -> "Z-Library ha rechazado la solicitud (400). Comprueba el servidor o usa un token válido."
        status in 200..299 -> "El servidor no ha confirmado el inicio de sesión."
        else -> "No se pudo iniciar sesión. El servidor respondió con HTTP $status."
    }
}

/** The file endpoint can answer with the bytes or with a temporary download URL. */
internal fun resolveZLibraryFile(initial: Request, execute: (Request) -> Response): Response {
    var request = initial
    repeat(3) {
        val response = execute(request)
        try {
            val type = response.body?.contentType()?.subtype.orEmpty()
            val json = type.contains("json", true) || response.peekBody(64).string().trimStart().startsWith("{")
            if (!json && response.isSuccessful && !type.contains("html", true)) return response
            val data = if (json) {
                val body = checkNotNull(response.body)
                val text = body.byteStream().readBoundedText(TransferLimits.CATALOG_PAGE, body.contentLength())
                runCatching { JSONObject(text) }.getOrNull()
            } else null
            val apiError = (data?.opt("error") as? String).orEmpty()
            val reason = apiError.ifBlank { data?.optString("message").orEmpty() }
            val failed = data?.has("success") == true && !data.optBoolean("success") && data.optInt("success") != 1
            if (response.code == 429 || reason.contains("limit", true)) throw IOException("Z-Library indica que se ha alcanzado el límite de descargas.")
            if (response.code in listOf(401, 403) || reason.contains("login", true) || reason.contains("credentials", true))
                throw IOException("Z-Library requiere volver a iniciar sesión.")
            if (!response.isSuccessful) throw IOException("Z-Library rechazó la descarga (HTTP ${response.code}).")
            if (failed || apiError.isNotBlank() && apiError != "0")
                throw IOException("Z-Library no ha autorizado la descarga de esta edición.")
            if (!json) throw IOException("Z-Library devolvió una página web en lugar del libro.")
            val location = listOf(data?.optJSONObject("file"), data)
                .mapNotNull { it?.opt("downloadLink") as? String }.firstOrNull { it.isNotBlank() }
                ?: throw IOException("Z-Library respondió sin un archivo ni un enlace de descarga.")
            val from = response.request.url
            val next = CatalogUrlSecurity.resolveRedirect(from, location.trim())
            if (next == from) throw IOException("Z-Library devolvió un enlace circular.")
            request = if (next.host == from.host && next.port == from.port) {
                response.request.newBuilder().url(next).build()
            } else {
                Request.Builder().url(next).header("User-Agent", ZLibraryClient.USER_AGENT).build()
            }
        } catch (error: Throwable) {
            response.close()
            throw error
        }
        response.close()
    }
    throw IOException("Z-Library devolvió demasiados enlaces consecutivos.")
}
