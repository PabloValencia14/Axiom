package org.readera.openreadera.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import org.readera.openreadera.OpenReadEraApplication
import org.readera.openreadera.ui.library.DocumentDetailsScreen
import org.readera.openreadera.ui.library.LibraryScreen
import org.readera.openreadera.ui.library.LibraryViewModel
import org.readera.openreadera.ui.reader.ReaderScreen
import org.readera.openreadera.ui.reader.ReaderViewModel
import org.readera.openreadera.ui.settings.SettingsScreen

@Composable
fun AppNavHost(
    openBookEvents: Flow<Long> = emptyFlow(),
    onOpenFile: (Uri) -> Unit = {},
    windowedMode: StateFlow<Boolean> = MutableStateFlow(false),
    resumeLastBook: Boolean = false
) {
    val isWindowed by windowedMode.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val context = LocalContext.current
    val app = context.applicationContext as OpenReadEraApplication
    val scope = rememberCoroutineScope()

    LaunchedEffect(openBookEvents) {
        openBookEvents.collectLatest { bookId ->
            navController.navigate(Screen.Reader.createRoute(bookId)) {
                launchSingleTop = true
            }
        }
    }

    var startupHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (startupHandled) return@LaunchedEffect
        startupHandled = true
        if (!resumeLastBook || !app.preferences.resumeLastBook.value) return@LaunchedEffect
        val last = app.repository.getAllBooksIncludingTrashList()
            .filter { !it.isTrash && it.lastOpened > 0L }.maxByOrNull { it.lastOpened } ?: return@LaunchedEffect
        if (withContext(Dispatchers.IO) { File(last.filePath).canRead() } &&
            navController.currentDestination?.route == Screen.Library.route
        ) navController.navigate(Screen.Reader.createRoute(last.id)) { launchSingleTop = true }
    }

    NavHost(navController = navController, startDestination = Screen.Library.route) {
        composable(Screen.Library.route) { libraryEntry ->
            val libraryViewModel = viewModel<LibraryViewModel>(
                factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return LibraryViewModel(app.repository, app.storageScanner) as T
                    }
                }
            )

            LaunchedEffect(libraryEntry) {
                val handle = libraryEntry.savedStateHandle
                handle.getStateFlow<String?>("assistant_section", null).collect { name ->
                    if (name != null) {
                        if (name.startsWith("ordenar_")) {
                            libraryViewModel.setSearchOpen(false)
                            libraryViewModel.setSection(org.readera.openreadera.ui.library.LibrarySection.ALL_DOCUMENTS)
                            libraryViewModel.setSortCriterion(org.readera.openreadera.ui.library.SortCriterion.valueOf(name.removePrefix("ordenar_")))
                        }
                        org.readera.openreadera.ui.library.LibrarySection.entries.find { it.name == name }?.let {
                            libraryViewModel.setSearchOpen(false)
                            libraryViewModel.setSection(it)
                        }
                        handle["assistant_section"] = null as String?
                    }
                }
            }
            LibraryScreen(
                viewModel = libraryViewModel,
                onOpenAssistant = { navController.navigate(Screen.LibraryChat.route) },
                onOpenBookDetails = { bookId ->
                    navController.navigate(Screen.DocumentDetails.createRoute(bookId))
                },
                onOpenReader = { bookId ->
                    navController.navigate(Screen.Reader.createRoute(bookId))
                },
                onOpenMatch = { id, page -> navController.navigate(Screen.Reader.createRoute(id) + "?page=$page") },
                onOpenFile = onOpenFile,
                onOpenSettings = {
                    navController.navigate(Screen.Settings.route)
                }
            )
        }

        composable(
            route = Screen.DocumentDetails.route,
            arguments = listOf(navArgument("bookId") { type = NavType.LongType })
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: 0L
            DocumentDetailsScreen(
                bookId = bookId,
                repository = app.repository,
                onBack = { navController.popBackStack() },
                onRead = { id ->
                    navController.navigate(Screen.Reader.createRoute(id))
                }
            )
        }

        composable(
            route = Screen.Reader.route,
            arguments = listOf(navArgument("bookId") { type = NavType.LongType },
                navArgument("page") { type = NavType.IntType; defaultValue = -1 },
                navArgument("assistant") { type = NavType.BoolType; defaultValue = false })
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: 0L
            val readerViewModel = viewModel<ReaderViewModel>(
                key = "reader_$bookId",
                factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return ReaderViewModel(
                            bookId = bookId,
                            repository = app.repository,
                            preferences = app.preferences,
                            engineManager = app.engineManager,
                            context = app,
                            requestedPage = backStackEntry.arguments?.getInt("page", -1) ?: -1
                        ) as T
                    }
                }
            )

            ReaderScreen(
                viewModel = readerViewModel,
                openAssistant = backStackEntry.arguments?.getBoolean("assistant") == true,
                onOpenChat = { id ->
                    navController.navigate(if (id == 0L) Screen.LibraryChat.route else Screen.Reader.chatRoute(id)) {
                        launchSingleTop = true
                    }
                },
                onBack = { navController.popBackStack() },
                onOpenDocumentDetails = {
                    navController.navigate(Screen.DocumentDetails.createRoute(bookId))
                },
                onOpenReader = { id -> navController.navigate(Screen.Reader.createRoute(id)) },
                onOpenAppSettings = { navController.navigate(Screen.Settings.route) },
                isWindowed = isWindowed
            )
        }

        composable(Screen.LibraryChat.route) {
            val chatScope = rememberCoroutineScope()
            val importFile = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri -> uri?.let(onOpenFile) }
            val controller = androidx.compose.runtime.remember {
                org.readera.openreadera.ui.reader.AiAssistantController(app, chatScope, 0L, app.repository) { null }
            }
            org.readera.openreadera.ui.reader.components.AiAssistantSheet(
                onNavigateAction = navigate@{ destination, id, page ->
                    when (destination) {
                        "escanear_biblioteca" -> scope.launch { app.storageScanner.scanStorage() }
                        "importar_archivo" -> importFile.launch(arrayOf("*/*"))
                        "ajustes" -> navController.navigate(Screen.Settings.route)
                        "ficha" -> navController.navigate(Screen.DocumentDetails.createRoute(id))
                        "chat" -> navController.navigate(Screen.Reader.chatRoute(id))
                        "lector" -> navController.navigate(Screen.Reader.createRoute(id) + if (page >= 0) "?page=$page" else "")
                        else -> {
                            val library = navController.getBackStackEntry(Screen.Library.route)
                            library.savedStateHandle["assistant_section"] = destination
                            return@navigate navController.popBackStack(Screen.Library.route, inclusive = false)
                        }
                    }
                    true
                },
                controller = controller, documentTitle = "Mi biblioteca", sourcePath = "", onCopy = {},
                currentPage = 0, pageCount = 0, selectedText = null, selectedPage = 0,
                onSelectedTextUsed = {}, onOpenPage = {}, onSaveNote = { _, _, _ -> },
                onOpenChat = { id -> if (id > 0) navController.navigate(Screen.Reader.chatRoute(id)) },
                onOpenDetails = { id -> navController.navigate(Screen.DocumentDetails.createRoute(id)) },
                onOpenSettings = { navController.navigate(Screen.Settings.route) },
                onDismiss = { navController.popBackStack() }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                preferences = app.preferences,
                onBack = { navController.popBackStack() },
                onTriggerScan = {
                    scope.launch {
                        app.storageScanner.scanStorage()
                    }
                }
            )
        }
    }
}
