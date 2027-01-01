package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val TTS_SLEEP_TIMER_CHOICES = listOf(
    null to "Desactivado",
    15 to "15 minutos",
    30 to "30 minutos",
    45 to "45 minutos",
    60 to "60 minutos"
)

@Composable
fun TtsSleepTimerButton(
    sleepTimerMinutes: Int?,
    onSelectSleepTimer: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        var showSleepTimerMenu by remember { mutableStateOf(false) }

        if (sleepTimerMinutes != null) {
            FilledTonalButton(
                onClick = { showSleepTimerMenu = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Timer,
                    contentDescription = "Temporizador de apagado",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "${sleepTimerMinutes}m",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            IconButton(
                onClick = { showSleepTimerMenu = true },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Timer,
                    contentDescription = "Temporizador de apagado: Desactivado. Elegir duración",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = showSleepTimerMenu,
            onDismissRequest = { showSleepTimerMenu = false }
        ) {
            Text(
                text = "Temporizador de apagado",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            HorizontalDivider()
            TTS_SLEEP_TIMER_CHOICES.forEach { (minutes, label) ->
                val isSelected = sleepTimerMinutes == minutes
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = if (minutes == null) Icons.Default.TimerOff else Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    text = {
                        Text(
                            text = label,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Seleccionado",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    onClick = {
                        onSelectSleepTimer(minutes)
                        showSleepTimerMenu = false
                    }
                )
            }
        }
    }
}

@Composable
fun TtsPlayerBar(
    isPlaying: Boolean,
    currentText: String,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onPrevWord: () -> Unit = {},
    onNextWord: () -> Unit = {},
    sleepTimerMinutes: Int?,
    onSelectSleepTimer: (Int?) -> Unit,
    isOled: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceContainerLow
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)

    Surface(
        modifier = modifier
            .widthIn(max = 560.dp)
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(28.dp),
        color = bgColor,
        tonalElevation = if (isOled) 0.dp else 3.dp,
        shadowElevation = if (isOled) 0.dp else 8.dp,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onStop, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Cerrar TTS", modifier = Modifier.size(20.dp))
            }
            if (currentText.isNotBlank()) {
                Text(
                    text = currentText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)
                )
            }
            IconButton(onClick = onPrevious, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Frase anterior", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onPrevWord, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Palabra anterior", modifier = Modifier.size(22.dp))
            }
            FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir"
                )
            }
            IconButton(onClick = onNextWord, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Palabra siguiente", modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SkipNext, contentDescription = "Frase siguiente", modifier = Modifier.size(20.dp))
            }
            TtsSleepTimerButton(
                sleepTimerMinutes = sleepTimerMinutes,
                onSelectSleepTimer = onSelectSleepTimer
            )
        }
    }
}
