package org.readera.openreadera.ui.settings
import org.readera.openreadera.ui.theme.AxiomTabs
import org.readera.openreadera.ui.theme.AxiomPreferenceGroup
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.readera.openreadera.OpenReadEraApplication
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.readera.openreadera.data.model.AppThemeMode
import org.readera.openreadera.data.model.ReaderColorTheme
import org.readera.openreadera.data.model.ReaderSettings
import org.readera.openreadera.data.preferences.ReaderPreferences
import org.readera.openreadera.engine.MobiConverter
import org.readera.openreadera.data.security.OpenRouterKeyStore
import org.readera.openreadera.ui.settings.components.ChatGptSettingsCard
import org.readera.openreadera.ui.settings.components.OpenRouterSettingsCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: ReaderPreferences? = null,
    onBack: () -> Unit,
    onTriggerScan: () -> Unit
) {
    var selectedCategoryTab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val packageInfo = remember(context) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        } catch (_: Exception) {
            null
        }
    }
    val appVersionName = packageInfo?.versionName ?: "1.0.1"
    val appVersionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        packageInfo?.longVersionCode ?: 2L
    } else {
        @Suppress("DEPRECATION")
        packageInfo?.versionCode?.toLong() ?: 2L
    }
    val openRouterKeyStore = remember(context) { OpenRouterKeyStore(context) }
    // Subscreen dialog states
    var showScanFilesDialog by remember { mutableStateOf(false) }
    var showPageTurningDialog by remember { mutableStateOf(false) }
    var showTtsSettingsDialog by remember { mutableStateOf(false) }
    var showIntegrationsDialog by remember { mutableStateOf(false) }
    var showAboutOpenReadEraDialog by remember { mutableStateOf(false) }
    var showAppThemeDialog by remember { mutableStateOf(false) }
    var showReaderThemeDialog by remember { mutableStateOf(false) }

    // Preferences states
    val appThemeMode by preferences?.appThemeMode?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(AppThemeMode.SYSTEM) }
    val dynamicColor by preferences?.dynamicColor?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(false) }
    val libraryCompactMode by preferences?.libraryCompactMode?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(false) }
    val readerSettings by preferences?.settings?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(ReaderSettings()) }
    val ttsSpeechRate by preferences?.ttsSpeechRate?.collectAsStateWithLifecycle() ?: remember { androidx.compose.runtime.mutableFloatStateOf(1.0f) }
    val useNeuralTtsOnline by preferences?.useNeuralTtsOnline?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(false) }

    // Toggle states
    val resumeBookOnStart by (preferences?.resumeLastBook ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AxiomTabs(
                labels = listOf("General", "Lectura", "Otros", "IA"),
                selected = selectedCategoryTab,
                onSelect = { selectedCategoryTab = it },
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Column(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .verticalScroll(key(selectedCategoryTab) { rememberScrollState() })
                    .padding(vertical = 8.dp)
            ) {
                when (selectedCategoryTab) {
                    // TAB 0: General
                    0 -> {
                        AxiomPreferenceGroup("Apariencia") {
                            SettingsItem(
                                title = "Tema de la interfaz",
                                subtitle = appThemeMode.title,
                                icon = Icons.Default.Palette,
                                onClick = { showAppThemeDialog = true }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.ColorLens,
                                title = "Color dinámico (Material You)",
                                subtitle = "Usa la paleta de colores del fondo de pantalla",
                                checked = dynamicColor,
                                onCheckedChange = { preferences?.updateDynamicColor(it) }
                            )
                        }
                        AxiomPreferenceGroup("Biblioteca") {
                            SettingsItem(
                                title = "Examinar archivos",
                                subtitle = "Configura escaneo y fuentes de biblioteca",
                                icon = Icons.Default.FolderOpen,
                                onClick = { showScanFilesDialog = true }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.ViewList,
                                title = "Lista compacta en biblioteca",
                                subtitle = "Muestra portadas pequeñas y densidad optimizada",
                                checked = libraryCompactMode,
                                onCheckedChange = { preferences?.updateLibraryCompactMode(it) }
                            )
                        }
                        AxiomPreferenceGroup("Al iniciar") {
                            SettingsSwitchItem(
                                icon = Icons.Default.MenuBook,
                                title = "Continuar la última lectura",
                                subtitle = "Continúa el último libro al iniciar la app",
                                checked = resumeBookOnStart,
                                onCheckedChange = { preferences?.updateResumeLastBook(it) }
                            )
                        }
                    }

                    // TAB 1: Lectura
                    1 -> {
                        AxiomPreferenceGroup("Página y texto") {
                            SettingsItem(
                                title = "Tema de lectura predeterminado",
                                subtitle = when (readerSettings.theme) {
                                    ReaderColorTheme.SYSTEM -> "Sistema (Sincronizado)"
                                    ReaderColorTheme.DAY -> "Día (Claro)"
                                    ReaderColorTheme.SEPIA -> "Sepia"
                                    ReaderColorTheme.NIGHT -> "Noche (Oscuro)"
                                    ReaderColorTheme.OLED -> "Negro Puro (OLED)"
                                },
                                icon = Icons.Default.ColorLens,
                                onClick = { showReaderThemeDialog = true }
                            )
                            SettingsItem(
                                title = "Paso de página e indicador de progreso",
                                subtitle = "Paginación global, animaciones y esquemas táctiles",
                                icon = Icons.Default.AutoStories,
                                onClick = { showPageTurningDialog = true }
                            )
                        }
                        AxiomPreferenceGroup("Lectura en voz alta") {
                            SettingsItem(
                                title = "Texto a voz (TTS)",
                                subtitle = "Velocidad personalizada: ${String.format(java.util.Locale.ROOT, "%.2f", ttsSpeechRate)}x",
                                icon = Icons.Default.VolumeUp,
                                onClick = { showTtsSettingsDialog = true }
                            )
                            if (preferences != null) PhononSettings(preferences)
                            SettingsSwitchItem(
                                icon = Icons.Default.RecordVoiceOver,
                                title = "Voz de Google en línea",
                                subtitle = "Al activarla, se desactiva Phonon y se envía el texto a Google.",
                                checked = useNeuralTtsOnline,
                                onCheckedChange = { preferences?.updateUseNeuralTtsOnline(it) }
                            )
                        }
                        AxiomPreferenceGroup("Consultas") {
                            SettingsItem(
                                title = "Traductor, diccionario y búsqueda web",
                                subtitle = "Integraciones con apps externas de consulta",
                                icon = Icons.Default.Translate,
                                onClick = { showIntegrationsDialog = true }
                            )
                        }
                        AxiomPreferenceGroup("Pantalla y gestos") {
                            SettingsSwitchItem(
                                icon = Icons.Default.Fullscreen,
                                title = "Modo pantalla completa",
                                subtitle = "Oculta barras de estado y navegación del sistema",
                                checked = readerSettings.fullScreen,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(fullScreen = it)) }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.Brightness6,
                                title = "Brillo por arrastre",
                                subtitle = "Ajusta el brillo deslizando en el borde izquierdo",
                                checked = readerSettings.edgeBrightness,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(edgeBrightness = it)) }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.DarkMode,
                                title = "Cambiar tema con un toque",
                                subtitle = "Cambia el tema de color tocando la esquina superior izquierda",
                                checked = readerSettings.cornerThemeToggle,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(cornerThemeToggle = it)) }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.BookmarkBorder,
                                title = "Señalador táctil",
                                subtitle = "Guarda marcador tocando la esquina superior derecha",
                                checked = readerSettings.cornerBookmark,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(cornerBookmark = it)) }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.ScreenLockPortrait,
                                title = "Mantener pantalla encendida",
                                subtitle = "Evita que la pantalla se apague mientras lees",
                                checked = readerSettings.keepScreenOn,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(keepScreenOn = it)) }
                            )
                            SettingsSwitchItem(
                                icon = Icons.Default.VolumeUp,
                                title = "Pasar página con los botones de volumen",
                                subtitle = "Bajar volumen avanza y subir volumen retrocede",
                                checked = readerSettings.volumeKeysTurnPages,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(volumeKeysTurnPages = it)) }
                            )
                        }
                        AxiomPreferenceGroup("Cómics") {
                            SettingsSwitchItem(
                                icon = Icons.Default.InvertColors,
                                title = "Invertir cómics en modo oscuro",
                                subtitle = "Invierte los colores de las páginas CBZ con los temas Noche y Negro Puro",
                                checked = readerSettings.invertImagesInDark,
                                onCheckedChange = { preferences?.updateReaderSwitches(readerSettings.copy(invertImagesInDark = it)) }
                            )
                        }
                    }

                    // TAB 2: Otros
                    2 -> {
                        AxiomPreferenceGroup("Aplicación") {
                            SettingsItem(
                                title = "Acerca de Axiom",
                                subtitle = "Versión $appVersionName (Open Source), novedades y licencias",
                                icon = Icons.Default.Info,
                                onClick = { showAboutOpenReadEraDialog = true }
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Conversor MOBI sin DRM", fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(8.dp))
                                val isAvailable = MobiConverter.isAvailable
                                Surface(
                                    shape = CircleShape,
                                    color = if (isAvailable) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    contentColor = if (isAvailable) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (isAvailable) Icons.Default.CheckCircle else Icons.Default.Info,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(if (isAvailable) "Disponible" else "No disponible")
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "MOBI, AZW y AZW3 sin DRM. Los documentos protegidos no se descifran.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    3 -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                .semantics(mergeDescendants = true) { heading() },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "IA e integraciones",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Asistente opcional para preguntar sobre tus documentos. Axiom pide permiso la primera vez que envía contenido de cada documento.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        ChatGptSettingsCard(modifier = Modifier.padding(horizontal = 16.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        OpenRouterSettingsCard(
                            keyStore = openRouterKeyStore,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    // Subscreens Dialogs
    if (showScanFilesDialog) {
        ScanFilesDialog(
            onTriggerScan = onTriggerScan,
            onDismiss = { showScanFilesDialog = false }
        )
    }

    if (showPageTurningDialog) {
        PageTurningDialog(onDismiss = { showPageTurningDialog = false })
    }

    if (showTtsSettingsDialog) {
        TtsSettingsDialog(
            speechRate = ttsSpeechRate,
            onSpeechRateChange = { preferences?.updateTtsSpeechRate(it) },
            onDismiss = { showTtsSettingsDialog = false }
        )
    }

    if (showIntegrationsDialog) {
        IntegrationsDialog(onDismiss = { showIntegrationsDialog = false })
    }

    if (showAboutOpenReadEraDialog) {
        AboutOpenReadEraDialog(
            versionName = appVersionName,
            versionCode = appVersionCode,
            onDismiss = { showAboutOpenReadEraDialog = false }
        )
    }

    if (showAppThemeDialog) {
        AppThemeDialog(
            currentMode = appThemeMode,
            onSelectMode = {
                preferences?.updateAppThemeMode(it)
                showAppThemeDialog = false
            },
            onDismiss = { showAppThemeDialog = false }
        )
    }

    if (showReaderThemeDialog) {
        ReaderThemeDialog(
            currentTheme = readerSettings.theme,
            onSelectTheme = {
                preferences?.updateTheme(it)
                showReaderThemeDialog = false
            },
            onDismiss = { showReaderThemeDialog = false }
        )
    }
}

@Composable
private fun SettingsItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    PreferenceRow(title, subtitle, icon, Modifier.clickable(onClick = onClick)) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    PreferenceRow(title, subtitle, icon, Modifier.toggleable(
        value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange
    )) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun PreferenceRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    interaction: Modifier,
    trailing: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodyMedium) },
        leadingContent = { Icon(icon, null, tint = colors.onSurfaceVariant) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = colors.surfaceContainer),
        modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).then(interaction)
    )
}

// Subdialogs
@Composable
private fun ScanFilesDialog(
    onTriggerScan: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            (context.applicationContext as OpenReadEraApplication).storageScanner.libraryFolders.add(uri)
            onTriggerScan()
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Examinar archivos", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Búsqueda y catalogación de libros y documentos en el almacenamiento del dispositivo y en Descargas.")
                Spacer(modifier = Modifier.height(4.dp))
                Text("Formatos con lector integrado:", fontWeight = FontWeight.SemiBold)
                Text("• PDF, EPUB, MOBI / AZW / AZW3 (sin DRM), FB2, TXT, DOCX, CBZ")
                Spacer(modifier = Modifier.height(4.dp))
                Text("Formatos indexados en biblioteca (sin motor de lectura):", fontWeight = FontWeight.SemiBold)
                Text("• DJVU, DOC, RTF, CBR, CHM")
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onTriggerScan()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Comenzar búsqueda")
                }
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Añadir una carpeta")
                }
                Text(
                    "Los libros de la carpeta se copian a la app. No necesita acceso a todos los archivos.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
private fun PageTurningDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pasaje de hojas e indicador", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Animación del pasaje de páginas: Deslizamiento suave")
                Spacer(modifier = Modifier.height(6.dp))
                Text("Pasaje horizontal: Esquema 1 (zonas táctiles laterales)", fontWeight = FontWeight.SemiBold)
                Text("Indicador de páginas: Barra con posición actual")
                Spacer(modifier = Modifier.height(6.dp))
                Text("Pasaje vertical: Desplazamiento dentro de cada página", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Aceptar") }
        }
    )
}

@Composable
private fun TtsSettingsDialog(
    speechRate: Float,
    onSpeechRateChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.VolumeUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Texto a voz (TTS)", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Velocidad del habla",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${String.format(java.util.Locale.ROOT, "%.2f", speechRate)}x",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Slider(
                        value = speechRate.coerceIn(0.5f, 2.0f),
                        onValueChange = { newRate ->
                            val rounded = (Math.round(newRate * 20f) / 20f).coerceIn(0.5f, 2.0f)
                            onSpeechRateChange(rounded)
                        },
                        valueRange = 0.5f..2.0f,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Aceptar") }
        }
    )
}

@Composable
private fun IntegrationsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Traductor, Diccionario y Web", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Traductor: Google Traductor (externo)")
                Text("Diccionario: ColorDict / GoldenDict (externo)")
                Text("Búsqueda Web: Navegador predeterminado")
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Aceptar") }
        }
    )
}

@Composable
private fun AboutOpenReadEraDialog(
    versionName: String,
    versionCode: Long,
    onDismiss: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val tabs = listOf("Lo nuevo", "Acerca de", "Licencias")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Axiom", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                AxiomTabs(tabs, tabIndex, { tabIndex = it })
                Spacer(modifier = Modifier.height(12.dp))
                when (tabIndex) {
                    0 -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                Text(
                                    text = "Versión $versionName (Open Source)",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("• Soporte de lectura integrado: EPUB, PDF, MOBI/AZW/AZW3 (conversión sin DRM), FB2, TXT/Markdown, DOCX y CBZ.\n• Catalogación e indexación en biblioteca: exploración de archivos locales con soporte ampliado (formatos como DJVU, DOC, RTF, CBR y CHM se indexan para su organización, pero no disponen de motor de lectura en esta versión).\n• Modos de lectura: Día, Noche, Sepia y Negro Puro OLED de alto contraste para pantallas AMOLED.\n• Herramientas de lectura: notas, citas, marcadores, texto a voz (TTS) y trazado con stylus con soporte nativo Android Ink.\n• Sincronización periódica en segundo plano con Google Drive para libros y progreso.\n• Interfaz Material 3 optimizada para teléfonos, tablets y orientación horizontal.")
                            }
                        }
                    }
                    1 -> {
                        Column {
                            Text(
                                text = "Axiom para Android — v$versionName ($versionCode)",
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Desarrollado con Jetpack Compose Material 3, AndroidX Lifecycle, Kotlin Coroutines, Room Database, Coil, ML Kit OCR / Document Scanner, PDFBox Android y libmobi JNI.")
                        }
                    }
                    2 -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                Text("Licencias de código abierto:", fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("• Axiom (código propio de la aplicación): GNU AGPL v3 o posterior (ver LICENSE)\n• libmobi (conversor JNI de terceros): GNU LGPL v3 o posterior\n• PDFBox Android (Tom Roush): Apache License 2.0\n• Google ML Kit (Text Recognition y Document Scanner): Google Play Services / Apache 2.0\n• Jetpack Compose y AndroidX: Apache License 2.0\n• Kotlin y Coroutines: Apache License 2.0\n• Room Database: Apache License 2.0\n• Coil (carga de imágenes): Apache License 2.0\n• OkHttp (cliente de red): Apache License 2.0\n• Jsoup (análisis HTML): MIT License\n• miniz (compresión): Dominio público / MIT")
                                Text("• Liberation Sans y Liberation Serif (fuentes incluidas para copias PDF traducidas): SIL Open Font License 1.1\n• Droid Sans Fallback (fuente CJK incluida, Android Open Source Project): Apache License 2.0")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
private fun AppThemeDialog(
    currentMode: AppThemeMode,
    onSelectMode: (AppThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tema de la interfaz", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                AppThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = (mode == currentMode),
                            onClick = { onSelectMode(mode) }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = mode.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
private fun ReaderThemeDialog(
    currentTheme: ReaderColorTheme,
    onSelectTheme: (ReaderColorTheme) -> Unit,
    onDismiss: () -> Unit
) {
    val themeOptions = listOf(
        ReaderColorTheme.SYSTEM to ("Sistema (Sincronizado)" to "Sigue automáticamente el tema claro u oscuro del dispositivo"),
        ReaderColorTheme.DAY to ("Día" to "Fondo marfil claro para lectura diurna"),
        ReaderColorTheme.SEPIA to ("Sepia" to "Tono cálido apergaminado suave"),
        ReaderColorTheme.NIGHT to ("Noche" to "Fondo carbón oscuro descansado"),
        ReaderColorTheme.OLED to ("Negro Puro (OLED)" to "Fondo negro absoluto (0% emisión) para pantallas AMOLED")
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tema de lectura predeterminado", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                themeOptions.forEach { (theme, pair) ->
                    val (title, desc) = pair
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTheme(theme) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = (theme == currentTheme),
                            onClick = { onSelectTheme(theme) }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}


@Composable
private fun PhononSettings(preferences: ReaderPreferences) {
    val context = LocalContext.current.applicationContext
    val selected by preferences.phononVoice.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(-1) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pack = org.readera.openreadera.tts.PhononPack
    SettingsItem(
        title = "Phonon · Español de España",
        subtitle = selected?.let { pack.label(it) } ?: "Desactivado · 13 voces sin conexión",
        icon = Icons.Default.RecordVoiceOver,
        onClick = {
            ready = pack.installed(context)
            open = true
        }
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Voces de Phonon") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!ready) {
                    Text("Descarga las 13 voces desde Hugging Face (206 MB). Los libros se leen en el dispositivo. Al descargar aceptas la licencia CC BY-NC 4.0 de Gradium para uso no comercial.")
                    TextButton(onClick = {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://creativecommons.org/licenses/by-nc/4.0/deed.es"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Consultar licencia") }
                    if (failed) Text("No se pudo verificar o descargar el paquete. Comprueba la conexión y el espacio disponible.", color = MaterialTheme.colorScheme.error)
                    if (progress >= 0) Text("Descargando y verificando… $progress %")
                }
                if (ready || selected != null) {
                    val options = listOf<String?>(null) + if (ready) pack.voices else emptyList()
                    options.forEach { id ->
                        Row(Modifier.fillMaxWidth().selectable(selected == id, role = androidx.compose.ui.semantics.Role.RadioButton) {
                            preferences.selectPhononVoice(id)
                            open = false
                        }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected == id, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(id?.let(pack::label) ?: "Desactivar Phonon")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!ready && progress < 0) TextButton(onClick = {
                progress = 0
                failed = false
                scope.launch {
                    try {
                        pack.install(context) { progress = it }
                        ready = true
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                    } finally {
                        progress = -1
                    }
                }
            }) { Text(if (failed) "Reintentar" else "Descargar") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cerrar") } }
    )
}
