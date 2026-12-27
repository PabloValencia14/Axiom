package org.readera.openreadera.ui.settings.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.readera.openreadera.data.ai.ChatGptAuth
import org.readera.openreadera.data.ai.ChatGptAuthState

@Composable
fun ChatGptSettingsCard(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.widthIn(max = 640.dp).fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        ChatGptConnection(Modifier.padding(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatGptConnection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val auth = remember(context) { ChatGptAuth.get(context) }
    val state by auth.state.collectAsStateWithLifecycle()
    val message by auth.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ChatGPT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        when (val current = state) {
            ChatGptAuthState.SignedOut -> {
                Text(
                    "Usa tu plan de ChatGPT, sin clave API. Las consultas consumen el límite de tu plan, compartido con Codex.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(onClick = { auth.signIn { openInBrowser(context, it) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Continuar con ChatGPT")
                }
            }
            ChatGptAuthState.WaitingForBrowser -> {
                Text(
                    "Termina de iniciar sesión en el navegador y vuelve a Axiom. Si la página se queda cargando, vuelve aquí para completar el acceso.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = auth::cancelSignIn, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancelar") }
            }
            is ChatGptAuthState.SignedIn -> {
                Text(
                    current.account.email.ifEmpty { "Cuenta conectada" } +
                        if (current.account.planEnabled) "\nUso del plan activado." else "\nFalta el permiso para usar tu plan.",
                    style = MaterialTheme.typography.bodyMedium
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current.account.planEnabled) {
                        OutlinedButton(
                            onClick = { openInBrowser(context, ChatGptAuth.USAGE_SETTINGS_URL) }, modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Ver uso") }
                    } else {
                        Button(
                            onClick = { auth.signIn { openInBrowser(context, it) } }, modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Activar uso del plan") }
                    }
                    TextButton(onClick = { scope.launch { auth.signOut() } }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cerrar sesión")
                    }
                }
            }
        }
        if (state != ChatGptAuthState.WaitingForBrowser && auth.hasRegistration) {
            TextButton(
                onClick = { auth.signIn(newAccount = true) { openInBrowser(context, it) } }, modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Conectar otra cuenta") }
        }
        message?.let {
            Text(
                it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

/** The session extra asks the browser for a Custom Tab, which keeps Axiom right behind it. */
private fun openInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(
        Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
    )
    context.startActivity(intent)
}
