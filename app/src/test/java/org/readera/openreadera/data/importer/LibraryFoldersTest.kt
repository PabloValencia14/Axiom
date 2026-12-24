package org.readera.openreadera.data.importer

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class LibraryFoldersTest {
    @Test fun importsNewReadableDocumentsOnceIncludingSubfolders() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val root = Files.createTempDirectory("library-folder-").toFile()
        File(root, "sub").mkdirs()
        for (name in listOf("uno.txt", "sub/dos.epub", "foto.jpg", ".oculto.txt", "conocido.txt")) {
            val file = File(root, name).apply { writeText("contenido") }
            shadowOf(context.contentResolver).registerInputStreamSupplier(Uri.fromFile(file)) { file.inputStream() }
        }
        val folders = LibraryFolders(context)
        val imported = mutableListOf<String>()
        suspend fun run() = folders.importFrom(
            DocumentFile.fromFile(root), setOf("txt", "epub"), { name, _ -> name == "conocido.txt" }
        ) { _, file -> imported += file.name }

        try {
            run()
            assertEquals(listOf("dos.epub", "uno.txt"), imported.sorted())
            run()
            assertEquals(2, imported.size)
        } finally { root.deleteRecursively() }
    }
}
