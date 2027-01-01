package org.readera.openreadera

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Test
import org.junit.Assert.*

class ElevenExportTest {
    @Test fun onlyNarrationCacheIsShared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "eleven").apply { mkdirs() }
        val text = "Al salir el sol, Inés abrió el cuaderno. ¿Dónde estaba el mapa?"
        val file = File.createTempFile("Prueba Axiom ", ".txt", folder)
        val authority = context.packageName + ".narration"
        try {
            file.writeText(text)
            val uri = FileProvider.getUriForFile(context, authority, file)
            assertEquals("text/plain", context.contentResolver.getType(uri))
            assertEquals(text, context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            assertTrue(runCatching {
                FileProvider.getUriForFile(context, authority, File(context.cacheDir, "private.txt"))
            }.exceptionOrNull() is IllegalArgumentException)
        } finally { file.delete() }
    }
}
