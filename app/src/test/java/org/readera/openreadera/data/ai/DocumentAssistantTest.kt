package org.readera.openreadera.data.ai

import android.content.Context
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.readera.openreadera.data.security.SecretCipher
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentAssistantTest {
    private val context = RuntimeEnvironment.getApplication()
    private val originalKeyProvider = SecretCipher.keyProvider
    private val bodies = mutableListOf<JSONObject>()
    private val responses = ArrayDeque<Pair<Int, String>>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        bodies += JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        val (code, body) = responses.removeFirst()
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test").body(body.toResponseBody()).build()
    }.build()
    private lateinit var client: ChatGptClient
    private val model = ChatGptModel("gpt-test", "Test", acceptsImages = true)

    @Before fun setUp() {
        val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        SecretCipher.keyProvider = { key }
        val preferences = context.getSharedPreferences("assistant_test", Context.MODE_PRIVATE)
        val auth = ChatGptAuth(preferences, http)
        auth.writeSession(
            ChatGptAuth.Session("c", "s", "", null, "token", null, ChatGptAuth.PLAN_SCOPE, System.currentTimeMillis() + 3_600_000)
        )
        client = ChatGptClient(auth, http)
    }

    @After fun tearDown() { SecretCipher.keyProvider = originalKeyProvider }

    private fun withTools(block: suspend (org.readera.openreadera.data.repository.BookRepository, Long) -> Unit) = runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, org.readera.openreadera.data.db.AppDatabase::class.java).build()
        try {
            val repo = org.readera.openreadera.data.repository.BookRepository(
                db.bookDao(), db.bookmarkDao(), db.quoteDao(), db.collectionDao(), db.searchHistoryDao()
            )
            val id = repo.insertBook(org.readera.openreadera.data.model.Book(title = "Atlas", filePath = "/private/atlas.pdf",
                format = "PDF", totalPages = 8))
            block(repo, id)
        } finally { db.close() }
    }

    private fun actions(repo: org.readera.openreadera.data.repository.BookRepository, id: Long = 0,
        doc: AiDocument? = null, confirm: suspend (String) -> Boolean = { true },
        navigate: suspend (String, Long, Int) -> Boolean = { _, _, _ -> false }
    ) = AxiomTools(repo, org.readera.openreadera.data.preferences.ReaderPreferences(context),
        org.readera.openreadera.data.stats.ReadingStatsManager(context), id, doc, confirm, navigate)

    private fun action(id: String, name: String, args: String) =
        JSONObject(call(id, "axiom_$name", args)).getJSONObject("item")

    @Test fun chatGptChangesLibraryAndSeesTheUpdatedCatalog() = withTools { repo, id ->
        val approvals = mutableListOf<String>()
        val tools = actions(repo, confirm = { approvals += it; true })
        responses += 200 to sse(call("change", "axiom_favorito", """{"libro":$id,"activar":true}"""))
        responses += 200 to sse(call("check", "buscar_biblioteca", """{"texto":"Atlas","filtro":"favoritos","inicio":0}"""))
        responses += 200 to answer("Hecho")
        val router = OpenRouterClient(org.readera.openreadera.data.security.OpenRouterKeyStore(context))
        LibraryAssistant(repo, client, router, tools).answer(model, emptyList(), "Añade Atlas a favoritos", {}, {})
        assertTrue(approvals.single().contains("Atlas"))
        assertTrue(repo.getBookByIdSync(id)!!.isFavorite)
        assertTrue(toolOutput(1, "change").contains("completada"))
        assertEquals(1, JSONObject(toolOutput(2, "check")).getInt("coincidencias"))
        assertFalse(bodies.toString().contains("/private/"))
    }

    @Test fun readerToolsRespectBookScopeAndPageNumbers() = withTools { repo, id ->
        val doc = FakeDocument(listOf("uno", "dos"))
        var destination = -1
        val tools = actions(repo, id, doc) { name, book, page ->
            assertEquals("pagina", name)
            assertEquals(id, book)
            destination = page
            true
        }
        assertTrue(tools.execute(action("x", "favorito", """{"libro":${id+1},"activar":true}""")).startsWith("Error"))
        assertTrue(tools.execute(action("y", "pagina", """{"pagina":999}""")).startsWith("Error"))
        val helper = assistant(doc).also { it.appTools = tools }
        responses += 200 to sse(call("jump", "axiom_pagina", """{"pagina":2}"""))
        responses += 200 to answer("Listo")
        helper.answerWithChatGpt(model, emptyList(), AiQuestion("Ve a la página 2"), {}, {})
        assertEquals(1, destination)
        assertFalse(bodies.first().getJSONArray("tools").toString().contains("axiom_papelera"))
        assertTrue(tools.execute(action("next", "pagina", """{"pagina":1}""")).contains("pantalla ha cambiado"))
        assertEquals(1, destination)
    }

    @Test fun rejectedInvalidAndRepeatedCallsCannotWrite() = withTools { repo, id ->
        var prompts = 0
        val tools = actions(repo, confirm = { prompts++; false })
        val request = action("a", "papelera", """{"libro":$id,"accion":"mover"}""")
        assertTrue(tools.execute(request).contains("rechazada"))
        assertTrue(tools.execute(request).startsWith("Error"))
        assertTrue(tools.execute(action("b", "favorito", """{"libro":$id,"activar":"true"}""")).startsWith("Error"))
        assertTrue(tools.execute(action("c", "favorito", """{"libro":$id,"activar":true,"path":"/"}""")).startsWith("Error"))
        assertTrue(tools.execute(action("d", "ajustar", """{"opcion":"fuente","valor":99}""")).startsWith("Error"))
        assertEquals(1, prompts)
        assertFalse(repo.getBookByIdSync(id)!!.isTrash)
        assertFalse(repo.getBookByIdSync(id)!!.isFavorite)
    }

    @Test fun noteCollectionAndSettingsArePersisted() = withTools { repo, id ->
        val tools = actions(repo)
        val add = action("a", "anotar", """{"libro":$id,"pagina":2,"tipo":"nota","texto":"Recordar"}""")
        assertTrue(tools.execute(add).contains("completada"))
        tools.execute(add)
        assertEquals(1, repo.getQuotesForBook(id).first().single().page)
        tools.execute(action("b", "coleccion", """{"libro":$id,"nombre":"Estudio","accion":"agregar"}"""))
        assertEquals("Estudio", repo.getCollectionsForBookSync(id).single().name)
        tools.execute(action("c", "ajustar", """{"opcion":"fuente","valor":22}"""))
        assertEquals(22, org.readera.openreadera.data.preferences.ReaderPreferences(context).settings.value.fontSizeSp)
    }
    @Test fun approvalIsBoundToTheReviewedBookVersion() = withTools { repo, id ->
        val tools = actions(repo, confirm = {
            repo.toggleFavorite(id)
            true
        })
        val result = tools.execute(action("race", "papelera", """{"libro":$id,"accion":"mover"}"""))
        assertTrue(result.contains("ha cambiado"))
        assertFalse(repo.getBookByIdSync(id)!!.isTrash)
    }

    @Test fun cancelledApprovalDoesNotSaveAnything() = withTools { repo, id ->
        val tools = actions(repo, confirm = { throw kotlinx.coroutines.CancellationException("cancelled") })
        try {
            tools.execute(action("cancel", "favorito", """{"libro":$id,"activar":true}"""))
            fail("Cancellation must propagate")
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertFalse(repo.getBookByIdSync(id)!!.isFavorite)
        }
    }

    @Test fun restoringTrashAndSharingUseTheSelectedBookOnly() = withTools { repo, id ->
        val tools = actions(repo) { target, bookId, _ -> target == "compartir" && bookId == id }
        tools.execute(action("remove", "papelera", """{"libro":$id,"accion":"mover"}"""))
        assertTrue(repo.getBookByIdSync(id)!!.isTrash)
        assertTrue(tools.execute(action("blocked", "compartir", """{"libro":$id}""")).startsWith("Error"))
        tools.execute(action("restore", "papelera", """{"libro":$id,"accion":"restaurar"}"""))
        assertFalse(repo.getBookByIdSync(id)!!.isTrash)
        assertTrue(tools.execute(action("share", "compartir", """{"libro":$id}""")).contains("interfaz"))
    }

    @Test fun `library queries only return matching active books without paths or notes`() = runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, org.readera.openreadera.data.db.AppDatabase::class.java).build()
        try {
            val repo = org.readera.openreadera.data.repository.BookRepository(
                db.bookDao(), db.bookmarkDao(), db.quoteDao(), db.collectionDao(), db.searchHistoryDao()
            )
            val book = org.readera.openreadera.data.model.Book(title = "Atlas", filePath = "/private/atlas.pdf",
                annotation = "private note", format = "PDF", isFavorite = true, progressPercent = 42f)
            repo.insertBook(book)
            repo.insertBook(book.copy(title = "Atlas eliminado", syncId = "trash", isTrash = true))
            repo.insertBook(book.copy(title = "Atlas secundario", syncId = "second", isFavorite = false))
            responses += 200 to sse(call("lib", "buscar_biblioteca", """{"texto":"atlas","filtro":"favoritos","inicio":0}"""))
            responses += 200 to answer("Atlas")
            val router = OpenRouterClient(org.readera.openreadera.data.security.OpenRouterKeyStore(context))
            LibraryAssistant(repo, client, router).answer(model, emptyList(), "Atlas", {}, {})
            val output = JSONObject(toolOutput(1, "lib"))
            assertEquals(1, output.getInt("coincidencias"))
            assertEquals(42, output.getJSONArray("libros").getJSONObject(0).getInt("porcentaje"))
            assertFalse("private" in output.toString())
        } finally {
            db.close()
        }
    }

    @Test fun `model settings survive tool calls and stay within the catalog`() = runBlocking {
        val catalog = ChatGptModel.fromCatalog(JSONObject("""{
            "slug":"test","default_reasoning_level":"medium",
            "supported_reasoning_levels":[{"effort":"medium"},{"effort":"max"}],
            "service_tiers":[{"id":"priority"}]
        }"""))
        assertEquals("medium", catalog.defaultEffort)
        val helper = assistant(FakeDocument(listOf("texto")))
        responses += 200 to sse(call("c1", "leer_paginas", """{"desde":1,"hasta":1}"""))
        responses += 200 to answer("ok")
        helper.answerWithChatGpt(catalog.configured("max", true), emptyList(), AiQuestion("?"), {}, {})
        assertEquals(2, bodies.size)
        bodies.forEach {
            assertEquals("max", it.getJSONObject("reasoning").getString("effort"))
            assertEquals("priority", it.getString("service_tier"))
        }
        responses += 200 to answer("ok")
        helper.answerWithChatGpt(model.configured("max", true), emptyList(), AiQuestion("?"), {}, {})
        assertFalse(bodies.last().has("reasoning"))
        assertFalse(bodies.last().has("service_tier"))
    }

    @Test fun `answers after searching and reading pages at the end of a long document`() = runBlocking {
        val document = FakeDocument(List(300) { page ->
            if (page == 287) "El experimento de fotosíntesis dio un rendimiento del 42 %." else "Relleno común $page. ".repeat(60)
        })
        responses += 200 to sse(call("c1", "buscar", """{"consulta":"rendimiento fotosintesis"}"""))
        responses += 200 to sse(call("c2", "leer_paginas", """{"desde":288,"hasta":288}"""))
        responses += 200 to answer("El rendimiento fue ", "del 42 % [p. 288].")
        val statuses = mutableListOf<String>()
        val text = StringBuilder()
        assistant(document).answerWithChatGpt(model, emptyList(), AiQuestion("¿Qué rendimiento hubo?"), statuses::add) { text.append(it) }

        assertEquals("El rendimiento fue del 42 % [p. 288].", text.toString())
        assertTrue("[p. 288]" in toolOutput(1, "c1"))
        assertTrue("42 %" in toolOutput(2, "c2"))
        assertTrue("Leyendo la página 288…" in statuses)
        val body = bodies.first()
        assertFalse(body.getBoolean("store"))
        assertTrue(body.getBoolean("stream"))
        assertEquals("namespace", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertFalse("max_output_tokens" in body.keys().asSequence())
    }

    @Test fun `sends a page as an image and replays reasoning items`() = runBlocking {
        responses += 200 to sse(
            """{"type":"response.output_item.done","item":{"type":"reasoning","id":"r1","encrypted_content":"abc","summary":[]}}""",
            call("c1", "ver_pagina", """{"pagina":1}""")
        )
        responses += 200 to answer("Es una gráfica.")
        assistant(FakeDocument(listOf(""))).answerWithChatGpt(model, emptyList(), AiQuestion("¿Qué se ve?"), {}, {})
        val input = bodies[1].getJSONArray("input")
        val items = (0 until input.length()).map(input::getJSONObject)
        assertTrue(items.any { it.optString("encrypted_content") == "abc" })
        val image = items.last().getJSONArray("output").getJSONObject(0)
        assertTrue(image.getString("image_url").startsWith("data:image/jpeg;base64,"))
    }

    @Test fun `bad tool arguments are reported to the model instead of failing`() = runBlocking {
        responses += 200 to sse(
            call("c1", "leer_paginas", """{"desde":0,"hasta":9}"""), call("c2", "leer_paginas", "{"), call("c3", "otra", "{}")
        )
        responses += 200 to answer("Listo")
        assistant(FakeDocument(listOf("uno", "dos"))).answerWithChatGpt(model, emptyList(), AiQuestion("?"), {}, {})
        assertTrue("de la 1 a la 2" in toolOutput(1, "c1"))
        assertTrue(toolOutput(1, "c2").startsWith("Error"))
        assertTrue(toolOutput(1, "c3").startsWith("Error"))
    }

    @Test fun `stops asking for tools when the round limit is reached`() = runBlocking {
        repeat(16) { responses += 200 to sse(call("c$it", "ver_indice", "{}")) }
        responses += 200 to answer("Fin")
        val text = StringBuilder()
        assistant(FakeDocument(listOf("x"))).answerWithChatGpt(model, emptyList(), AiQuestion("?"), {}) { text.append(it) }
        assertEquals("Fin", text.toString())
        assertEquals("none", bodies.last().getString("tool_choice"))
    }

    @Test fun `maps plan errors before and during the stream`() = runBlocking {
        val limit = """{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}"""
        responses += 429 to limit
        assertEquals(AiErrorKind.USAGE_LIMIT, failure())
        responses += 200 to event("""{"type":"response.failed","response":$limit}""")
        assertEquals(AiErrorKind.USAGE_LIMIT, failure())
        responses += 403 to """{"detail":"region"}"""
        assertEquals(AiErrorKind.NOT_ELIGIBLE, failure())
        responses += 200 to event("""{"type":"response.output_text.delta","delta":"a medias"}""")
        assertEquals(AiErrorKind.OFFLINE, failure())
    }

    @Test fun `OpenRouter receives the relevant page of a long document within its limits`() = runBlocking {
        val pages = List(400) { if (it == 390) "La batalla de Lepanto ocurrió en 1571." else "Texto genérico número $it. ".repeat(80) }
        var sent = emptyList<OpenRouterMessage>()
        val assistant = DocumentAssistant(FakeDocument(pages), client) { sent = it; "En 1571 [p. 391]" }
        val history = List(30) { AiTurn(it % 2 == 0, "turno $it ".repeat(400)) }
        assistant.answerWithOpenRouter(history, AiQuestion("¿Cuándo fue la batalla de Lepanto?"), {}, {})
        assertTrue(sent.any { "1571" in it.content && "Página 391" in it.content })
        assertTrue(sent.all { it.content.length <= 16_384 })
        assertTrue(sent.sumOf { it.content.length } <= 65_536)

        assistant.answerWithOpenRouter(history, AiQuestion("Resume", wholeDocument = true), {}, {})
        val sampled = Regex("--- Página (\\d+) ---").findAll(sent.joinToString("") { it.content }).map { it.groupValues[1].toInt() }.toList()
        assertTrue(sampled.min() <= 5 && sampled.max() > 350)
        assertTrue(sent.sumOf { it.content.length } <= 65_536)
    }

    @Test fun `OpenRouter receives the recognized text of a scanned current page`() = runBlocking {
        var sent = emptyList<OpenRouterMessage>()
        val document = FakeDocument(listOf("", "Texto incrustado"), scanned = "Texto reconocido")
        DocumentAssistant(document, client) { sent = it; "ok" }.answerWithOpenRouter(emptyList(), AiQuestion("Explica"), {}, {})
        assertTrue(sent.any { "Texto reconocido" in it.content && "Texto incrustado" in it.content })

        val nearLimit = FakeDocument(listOf("") + List(35) { "x".repeat(1_000) }, scanned = "Texto reconocido ".repeat(400))
        DocumentAssistant(nearLimit, client) { sent = it; "ok" }.answerWithOpenRouter(emptyList(), AiQuestion("Explica"), {}, {})
        assertTrue(sent.any { "Texto reconocido" in it.content })
        assertTrue(sent.drop(1).dropLast(1).sumOf { it.content.length } <= 37_000)
    }

    @Test fun `OpenRouter receives a match near the end of a very long page`() = runBlocking {
        var sent = emptyList<OpenRouterMessage>()
        val document = FakeDocument(List(10) { "relleno ".repeat(1_000) + if (it == 7) "Lepanto ocurrió en 1571." else "" })
        DocumentAssistant(document, client) { sent = it; "ok" }.answerWithOpenRouter(emptyList(), AiQuestion("¿Cuándo fue Lepanto?"), {}, {})
        assertTrue(sent.any { "1571" in it.content })
    }

    @Test fun `summaries of dense documents sample up to the last page`() = runBlocking {
        var sent = emptyList<OpenRouterMessage>()
        DocumentAssistant(FakeDocument(List(300) { "palabra ".repeat(900) }), client) { sent = it; "ok" }
            .answerWithOpenRouter(emptyList(), AiQuestion("Resume", wholeDocument = true), {}, {})
        assertTrue(sent.any { "Página 300 " in it.content })
        assertTrue(sent.sumOf { it.content.length } <= 65_536)
    }

    private suspend fun failure(): AiErrorKind? = try {
        assistant(FakeDocument(listOf("x"))).answerWithChatGpt(model, emptyList(), AiQuestion("?"), {}, {})
        fail("Expected a failure")
        null
    } catch (error: AiException) {
        error.kind
    }

    private fun assistant(document: AiDocument) = DocumentAssistant(document, client) { error("OpenRouter must not be used") }

    private fun toolOutput(request: Int, callId: String): String {
        val input = bodies[request].getJSONArray("input")
        return (0 until input.length()).map(input::getJSONObject)
            .single { it.optString("type") == "function_call_output" && it.getString("call_id") == callId }.getString("output")
    }

    private fun call(id: String, name: String, arguments: String) = JSONObject().put("type", "response.output_item.done").put(
        "item", JSONObject().put("type", "function_call").put("call_id", id).put("namespace", "documento")
            .put("name", name).put("arguments", arguments).put("status", "completed")
    ).toString()

    private fun answer(vararg deltas: String) = sse(
        *deltas.map { JSONObject().put("type", "response.output_text.delta").put("delta", it).toString() }.toTypedArray()
    )

    private fun event(data: String) = "event: x\ndata: $data\n\n"
    private fun sse(vararg events: String) = events.joinToString("", transform = ::event) + event("""{"type":"response.completed","response":{}}""")

    private class FakeDocument(private val pages: List<String>, private val scanned: String = "") : AiDocument {
        override val title = "Prueba"
        override val author = ""
        override val pageCount = pages.size
        override val currentPage = 0
        override suspend fun embeddedText(page: Int) = pages[page]
        override suspend fun readableText(page: Int) = pages[page].ifBlank { scanned }
        override suspend fun pageJpeg(page: Int) = byteArrayOf(1, 2, 3)
        override suspend fun outline() = emptyList<AiOutlineEntry>()
        override fun annotations() = emptyList<AiAnnotation>()
    }
}
