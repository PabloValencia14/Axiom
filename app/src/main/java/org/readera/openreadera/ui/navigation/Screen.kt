package org.readera.openreadera.ui.navigation

sealed class Screen(val route: String) {
    object Library : Screen("library")
    object DocumentDetails : Screen("document_details/{bookId}") {
        fun createRoute(bookId: Long): String = "document_details/$bookId"
    }
    object LibraryChat : Screen("library_chat")
    object Reader : Screen("reader/{bookId}?page={page}&assistant={assistant}") {
        fun createRoute(bookId: Long): String = "reader/$bookId"
        fun chatRoute(bookId: Long): String = "reader/$bookId?assistant=true"
    }
    object Settings : Screen("settings")
}
