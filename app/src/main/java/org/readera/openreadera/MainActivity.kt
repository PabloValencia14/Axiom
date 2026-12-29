package org.readera.openreadera

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.readera.openreadera.data.importer.DocumentUriImporter
import org.readera.openreadera.data.model.Book
import org.readera.openreadera.data.model.BookStatus
import org.readera.openreadera.engine.DocumentFormat
import org.readera.openreadera.ui.library.components.LibraryAccessDialog
import org.readera.openreadera.ui.navigation.AppNavHost
import org.readera.openreadera.ui.theme.OpenReadEraTheme

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private val openBookEvents = Channel<Long>(Channel.BUFFERED)
    private val openBookEventFlow = openBookEvents.receiveAsFlow()
    private val windowedMode = MutableStateFlow(false)

    private val showLibraryAccess = MutableStateFlow(false)

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val app = applicationContext as OpenReadEraApplication
            app.storageScanner.libraryFolders.add(uri)
            lifecycleScope.launch { app.storageScanner.scanStorage() }
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        Log.i(TAG, "Storage permissions result: $permissions")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        windowedMode.value = isInMultiWindowMode

        val initialUri = getIncomingUri(intent)
        val app = applicationContext as OpenReadEraApplication
        setContent {
            val appThemeMode by app.preferences.appThemeMode.collectAsStateWithLifecycle()
            val dynamicColor by app.preferences.dynamicColor.collectAsStateWithLifecycle()

            OpenReadEraTheme(
                appThemeMode = appThemeMode,
                dynamicColor = dynamicColor
            ) {
                val lightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                androidx.compose.runtime.DisposableEffect(lightSurface) {
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightStatusBars = lightSurface
                    bars.isAppearanceLightNavigationBars = lightSurface
                    onDispose { }
                }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavHost(
                        openBookEvents = openBookEventFlow,
                        onOpenFile = ::handleIncomingUri,
                        windowedMode = windowedMode,
                        resumeLastBook = intent?.action == Intent.ACTION_MAIN
                    )
                    val askAccess by showLibraryAccess.collectAsStateWithLifecycle()
                    if (askAccess) LibraryAccessDialog(
                        onChooseFolder = { showLibraryAccess.value = false; folderPicker.launch(null) },
                        onAllFiles = { showLibraryAccess.value = false; requestAllFilesAccess() },
                        onDismiss = { showLibraryAccess.value = false }
                    )
                }
            }
        }

        val libraryFolders = app.storageScanner.libraryFolders
        showLibraryAccess.value = savedInstanceState == null && initialUri == null &&
            !hasStoragePermission() && libraryFolders.uris.isEmpty()
        initialUri?.let(::handleIncomingUri)
    }

    override fun onResume() {
        super.onResume()
        val app = applicationContext as OpenReadEraApplication
        if (hasStoragePermission() || app.storageScanner.libraryFolders.uris.isNotEmpty()) {
            lifecycleScope.launch {
                app.storageScanner.scanStorage(force = false)
            }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        windowedMode.value = isInMultiWindowMode
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    // Activity.dispatchKeyEvent is public on all supported Android versions.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        org.readera.openreadera.ui.reader.ReaderEventBus.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    startActivity(intent)
                }
            }
        } else if (!hasStoragePermission()) {
            requestPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        getIncomingUri(intent)?.let(::handleIncomingUri)
    }

    private fun getIncomingUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> getSharedUri(intent)
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun getSharedUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun handleIncomingUri(uri: Uri) {
        lifecycleScope.launch {
            try {
                val app = applicationContext as OpenReadEraApplication
                val file = DocumentUriImporter.import(this@MainActivity, uri)
                if (file == null) {
                    Log.e(TAG, "Cannot import document (${uri.scheme})")
                    return@launch
                }
                val importedDirPath = java.io.File(filesDir, "imported").canonicalPath + java.io.File.separator
                val sha1 = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { computeSha1(file) }
                val existingByPath = app.repository.getBookByPath(file.absolutePath)
                val existingByContent = if (existingByPath == null) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        app.repository.getAllBooksList().firstOrNull { existing ->
                            if (!existing.sha1.equals(sha1, ignoreCase = true)) return@firstOrNull false
                            val existingFile = java.io.File(existing.filePath)
                            existingFile.exists() &&
                                existingFile.length() == file.length() &&
                                computeSha1(existingFile).equals(sha1, ignoreCase = true)
                        }
                    }
                } else {
                    null
                }
                val existing = existingByPath ?: existingByContent
                if (existingByContent != null &&
                    file.absolutePath != existingByContent.filePath &&
                    file.canonicalPath.startsWith(importedDirPath)
                ) {
                    file.delete()
                }
                val book = Book(
                    title = file.nameWithoutExtension.replace('_', ' '),
                    filePath = existing?.filePath ?: file.absolutePath,
                    format = DocumentFormat.fromPath(file.absolutePath).displayName,
                    fileSize = file.length(),
                    sha1 = sha1,
                    status = BookStatus.READING,
                    lastOpened = System.currentTimeMillis()
                )
                val bookId = existing?.id ?: app.repository.insertBook(book)
                val storedBook = app.repository.getBookByIdSync(bookId) ?: book.copy(id = bookId)
                if (existing == null) app.storageScanner.classifyBook(storedBook)
                Log.i(TAG, "Opened document $bookId")
                openBookEvents.send(bookId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open document: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun computeSha1(file: java.io.File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-1")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16384)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
