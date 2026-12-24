package org.readera.openreadera.data.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import java.io.File

/** Folders chosen with the system picker. Their documents are copied once into app storage. */
class LibraryFolders(private val context: Context) {
    private val prefs = context.getSharedPreferences("library_folders", Context.MODE_PRIVATE)

    val uris: Set<String> get() = prefs.getStringSet(KEY_FOLDERS, null).orEmpty().toSet()

    fun add(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.edit().putStringSet(KEY_FOLDERS, uris + uri.toString()).apply()
    }

    /** [known] skips documents already in the library; [onImported] indexes each new copy. */
    suspend fun importNew(
        extensions: Set<String>,
        known: (name: String, size: Long) -> Boolean,
        onImported: suspend (name: String, file: File) -> Unit
    ) {
        for (folder in uris) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(folder)) ?: continue
            importFrom(root, extensions, known, onImported)
        }
    }

    internal suspend fun importFrom(
        folder: DocumentFile,
        extensions: Set<String>,
        known: (name: String, size: Long) -> Boolean,
        onImported: suspend (name: String, file: File) -> Unit
    ) {
        for (entry in folder.listFiles()) {
            val name = entry.name ?: continue
            if (name.startsWith(".")) continue
            if (entry.isDirectory) {
                importFrom(entry, extensions, known, onImported)
                continue
            }
            if (name.substringAfterLast('.', "").lowercase() !in extensions) continue
            val id = entry.uri.toString()
            val done = prefs.getStringSet(KEY_IMPORTED, null).orEmpty()
            if (id in done) continue
            try {
                if (!known(name, entry.length())) {
                    onImported(name, DocumentUriImporter.importContentUri(context, entry.uri) ?: continue)
                }
                prefs.edit().putStringSet(KEY_IMPORTED, done + id).apply()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cannot import a folder document: ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "LibraryFolders"
        const val KEY_FOLDERS = "folders"
        const val KEY_IMPORTED = "imported"
    }
}
