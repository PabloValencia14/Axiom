package org.readera.openreadera.ui.reader.components

import android.content.Intent
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import org.readera.openreadera.tts.ElevenReader
import org.readera.openreadera.tts.ReadingExport

@Composable
internal fun ElevenAccessButton() {
    val context = LocalContext.current
    var explain by remember { mutableStateOf(false) }
    val granted = android.app.NotificationManager::class.java.let {
        if (android.os.Build.VERSION.SDK_INT >= 27)
            context.getSystemService(it).isNotificationListenerAccessGranted(ElevenReader.access(context))
        else androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    if (!granted) TextButton(onClick = { explain = true }) { Text("Activar controles en Axiom · Opcional") }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Controlar ElevenReader") },
        text = { Text("Android exige acceso a las notificaciones para controlar otro reproductor. Este permiso es amplio. Axiom solo consulta la sesión multimedia de ElevenReader y no guarda notificaciones. Puedes abrir el texto sin concederlo.") },
        confirmButton = { TextButton(onClick = {
            explain = false
            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }) { Text("Abrir ajustes") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Cancelar") } }
    )
}

@Composable
internal fun ElevenTransfer(prepare: suspend () -> ReadingExport, done: (ReadingExport?) -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<ReadingExport?>(null) }
    val scope = rememberCoroutineScope()
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val item = pending
        if (uri != null && item != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                        item.file.inputStream().use { it.copyTo(output) }
                    }
                }
                context.packageManager.getLaunchIntentForPackage(ElevenReader.PACKAGE)?.let { context.startActivity(it) }
                done(item)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "No se pudo guardar el archivo." }
        }
    }
    LaunchedEffect(Unit) {
        try {
            if (!ElevenReader.installed(context)) {
                ElevenReader.openStore(context)
                done(null)
                return@LaunchedEffect
            }
            val result = prepare()
            ensureActive()
            pending = result
            ElevenReader.share(context, result.file)
            done(result)
        } catch (e: CancellationException) {
            throw e
        } catch (_: android.content.ActivityNotFoundException) {
            error = "ElevenReader no acepta el envío directo de este archivo."
        } catch (_: Exception) {
            error = "No se pudo enviar el texto. Comprueba que las páginas tengan texto legible."
        }
    }
    AlertDialog(onDismissRequest = { done(null) }, title = { Text("ElevenReader") },
        text = { if (error == null) Column { Text("Preparando texto…"); LinearProgressIndicator() } else Text(error!!) },
        dismissButton = {
            pending?.takeIf { error != null }?.let { item ->
                TextButton(onClick = { save.launch(item.file.name) }) { Text("Guardar TXT") }
            }
        },
        confirmButton = { TextButton(onClick = { done(null) }) { Text(if (error == null) "Cancelar" else "Cerrar") } })
}

@Composable
internal fun ElevenControls(export: ReadingExport, modifier: Modifier, onPosition: (Pair<Int,Int>?) -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onPosition)
    var controller by remember(export) { mutableStateOf<android.media.session.MediaController?>(null) }
    var state by remember(export) { mutableStateOf<PlaybackState?>(null) }
    val prefs = remember { context.getSharedPreferences("narration_ui", 0) }
    var pace by remember { mutableIntStateOf(prefs.getInt("eleven_highlight_pace", 86).coerceIn(65, 110)) }
    var adjusting by remember { mutableStateOf(false) }
    val clock = remember(export) { org.readera.openreadera.tts.ElevenClock() }
    var follow by remember(export) { mutableStateOf(true) }
    var canFollow by remember(export) { mutableStateOf(false) }
    LaunchedEffect(export, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val session = ElevenReader.sessions(context).filter {
                    it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.removeSuffix(".txt") == export.mediaTitle
                }.maxByOrNull { it.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L }
                controller = session
                val playback = session?.playbackState
                state = playback
                val meta = session?.metadata
                val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                canFollow = !export.selection && export.mediaTitle in title && duration > 0 && (playback?.position ?: -1) >= 0
                if (follow && canFollow && playback != null && playback.state != PlaybackState.STATE_STOPPED) {
                    val time = clock.read(playback.position, duration, playback.lastPositionUpdateTime,
                        SystemClock.elapsedRealtime(), playback.playbackSpeed, playback.state == PlaybackState.STATE_PLAYING)
                    latest(export.position((time * pace / 100).coerceAtMost(duration), duration))
                } else latest(null)
                delay(if (follow && canFollow) 250 else 1200)
            }
        }
    }
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 4.dp) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                context.packageManager.getLaunchIntentForPackage(ElevenReader.PACKAGE)?.let { context.startActivity(it) }
            }) { Text("ElevenReader") }
            val playing = state?.state == PlaybackState.STATE_PLAYING
            val action = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
            if (((state?.actions ?: 0L) and (action or PlaybackState.ACTION_PLAY_PAUSE)) != 0L) {
                IconButton(onClick = {
                    controller?.transportControls?.let { if (playing) it.pause() else it.play() }
                }) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pausar" else "Reanudar") }
            }
            if (canFollow) FilterChip(selected = follow, onClick = { follow = !follow }, label = { Text("Seguir ≈") })
            IconButton(onClick = dismiss) { Icon(Icons.Default.Close, "Ocultar controles") }
        }
    }
}
