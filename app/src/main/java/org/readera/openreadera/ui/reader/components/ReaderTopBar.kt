package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTopBar(
    title: String,
    author: String,
    currentPage: Int,
    totalPages: Int,
    isBookmarked: Boolean,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    onAddQuote: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenSearch: () -> Unit,
    onStartTts: () -> Unit,
    canStartPresentation: Boolean,
    onStartPresentation: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReview: () -> Unit,
    onShareFile: () -> Unit,
    onAddToCollections: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenDocumentDetails: () -> Unit,
    onOpenAssistant: () -> Unit = {},
    onAddToHistory: () -> Unit = {},
    onManagePdfPages: () -> Unit = {},
    onCreateSearchableCopy: () -> Unit = {},
    onExportPdfImages: () -> Unit = {},
    onExportPdfText: () -> Unit = {},
    onSignPdf: () -> Unit,
    isPdf: Boolean = false,
    onOpenTextSelector: () -> Unit = {},
    onOpenTranslate: () -> Unit = {},
    pageQuotesCount: Int = 0,
    isOled: Boolean = false,
    isWritingMode: Boolean = false,
    onWritingModeToggle: () -> Unit = {},
    onStudy: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showMoreMenu by remember { mutableStateOf(false) }
    var group by remember(showMoreMenu) { mutableStateOf<ReaderMenu?>(null) }
    val isPhone = LocalConfiguration.current.screenWidthDp < 600
    Surface(
        modifier = modifier.statusBarsPadding().widthIn(max = 840.dp).fillMaxWidth().padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.large,
        color = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = if (isOled) 0.dp else 2.dp,
        shadowElevation = if (isOled) 0.dp else 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Salir de la lectura"
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$author • Pág. ${currentPage + 1} de $totalPages",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onOpenAssistant) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "Asistente de IA", tint = MaterialTheme.colorScheme.primary)
            }
            if (!isPhone) {
                IconButton(onClick = onOpenSearch) { Icon(Icons.Default.Search, "Buscar texto") }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Tune, "Ajustes de lectura") }
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Señalador",
                        tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onOpenToc) {
                    BadgedBox(badge = {
                        if (pageQuotesCount > 0) Badge { Text(pageQuotesCount.toString()) }
                    }) {
                        Icon(Icons.Default.FormatListBulleted, contentDescription = "Contenidos / Señaladores / Citas")
                    }
                }
            }

            // Más opciones (menú 3 puntos)
            Box {
                IconButton(
                    onClick = {
                        showMoreMenu = !showMoreMenu
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Más opciones",
                        tint = if (showMoreMenu) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }

                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                    @Composable
                    fun action(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(icon, null) },
                            text = { Text(label) },
                            onClick = { showMoreMenu = false; run() }
                        )
                    }
                    if (group != null) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) },
                            text = { Text("Volver", fontWeight = FontWeight.SemiBold) },
                            onClick = { group = null }
                        )
                        HorizontalDivider()
                    }
                    when (group) {
                        ReaderMenu.PDF -> {
                            action("Gestionar páginas", Icons.Default.AutoStories, onManagePdfPages)
                            action("Firmar PDF", Icons.Default.Draw, onSignPdf)
                            action("Crear copia con OCR", Icons.Default.DocumentScanner, onCreateSearchableCopy)
                            action("Exportar imágenes (ZIP)", Icons.Default.Image, onExportPdfImages)
                            action("Exportar texto", Icons.Default.Article, onExportPdfText)
                        }
                        ReaderMenu.DOCUMENT -> {
                            action("Acerca del documento", Icons.Default.Info, onOpenDocumentDetails)
                            action("Añadir a Leyendo ahora", Icons.Default.BookmarkAdd, onAddToHistory)
                            action("Añadir a colección", Icons.Default.FolderOpen, onAddToCollections)
                            action("Mi reseña", Icons.Default.Star, onOpenReview)
                            action("Compartir archivo", Icons.Default.Share, onShareFile)
                            HorizontalDivider()
                            action("Enviar a la papelera", Icons.Default.DeleteOutline, onMoveToTrash)
                        }
                        ReaderMenu.STUDY -> {
                            action("Panel de estudio", Icons.Default.AutoStories, onStudy)
                            action("Añadir cita o nota", Icons.Default.EditNote, onAddQuote)
                            action("Resaltar texto", Icons.Default.FormatColorText, onOpenTextSelector)
                            action("Traducir documento", Icons.Default.Translate, onOpenTranslate)
                        }
                        null -> {
                            if (isPhone) {
                                action(if (isBookmarked) "Quitar señalador" else "Añadir señalador",
                                    if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, onToggleBookmark)
                                action("Contenidos, señaladores y citas", Icons.Default.FormatListBulleted, onOpenToc)
                                action("Buscar texto", Icons.Default.Search, onOpenSearch)
                                action("Ajustes de lectura", Icons.Default.Tune, onOpenSettings)
                            }
                            action("Leer en voz alta", Icons.Default.VolumeUp, onStartTts)
                            action(if (isWritingMode) "Cerrar escritura" else "Herramientas de escritura",
                                Icons.Default.Draw, onWritingModeToggle)
                            if (canStartPresentation) action("Iniciar presentación", Icons.Default.Slideshow, onStartPresentation)
                            HorizontalDivider()
                            ReaderMenu.entries.forEach { item ->
                                if (item != ReaderMenu.PDF || isPdf) {
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(item.icon, null) },
                                        text = { Text(item.title) },
                                        trailingIcon = { Icon(Icons.Default.ChevronRight, null) },
                                        onClick = { group = item }
                                    )
                                }
                            }
                        }
                    }
                }

            }
        }
    }
}

private enum class ReaderMenu(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    STUDY("Estudio y anotaciones", Icons.Default.AutoStories),
    PDF("Herramientas PDF", Icons.Default.PictureAsPdf),
    DOCUMENT("Documento", Icons.Default.Description)
}
