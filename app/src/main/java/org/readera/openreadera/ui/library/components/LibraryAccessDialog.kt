package org.readera.openreadera.ui.library.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun LibraryAccessDialog(onChooseFolder: () -> Unit, onAllFiles: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añade tus libros") },
        text = {
            Text(
                "Elige una carpeta y Axiom copiará sus libros a la app. " +
                    "También puedes darle acceso a todos los archivos para leerlos donde están, sin copiarlos."
            )
        },
        confirmButton = { Button(onClick = onChooseFolder) { Text("Elegir carpeta") } },
        dismissButton = {
            Column {
                TextButton(onClick = onAllFiles) { Text("Acceso a todos los archivos") }
                TextButton(onClick = onDismiss) { Text("Ahora no") }
            }
        }
    )
}
