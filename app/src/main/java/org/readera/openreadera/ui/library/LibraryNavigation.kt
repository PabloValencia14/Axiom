package org.readera.openreadera.ui.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

internal enum class LibraryDestination(val label: String, val icon: ImageVector, val sections: List<LibrarySection>) {
    HOME("Inicio", Icons.AutoMirrored.Filled.MenuBook, listOf(LibrarySection.READING_NOW, LibrarySection.FAVORITES, LibrarySection.TO_READ, LibrarySection.HAVE_READ)),
    LIBRARY("Biblioteca", Icons.Default.LibraryBooks, listOf(LibrarySection.ALL_DOCUMENTS, LibrarySection.AUTHORS, LibrarySection.SERIES, LibrarySection.COLLECTIONS, LibrarySection.FORMATS, LibrarySection.FOLDERS)),
    EXPLORE("Explorar", Icons.Default.Explore, listOf(LibrarySection.OPDS_CATALOGS, LibrarySection.ACADEMIC_PAPERS, LibrarySection.COMICS_MANGA, LibrarySection.ZLIBRARY, LibrarySection.DOWNLOADS)),
    NOTES("Notas", Icons.Default.FormatQuote, listOf(LibrarySection.QUOTES)),
    MORE("Más", Icons.Default.MoreHoriz, listOf(LibrarySection.JOURNAL, LibrarySection.READING_STATS, LibrarySection.DRIVE_SYNC, LibrarySection.TRASH))
}

internal fun libraryDestination(section: LibrarySection): LibraryDestination =
    LibraryDestination.entries.first { section in it.sections }
