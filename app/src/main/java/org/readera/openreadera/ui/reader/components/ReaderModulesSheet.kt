package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.readera.openreadera.data.model.DockEdge
import org.readera.openreadera.data.model.ReaderLayoutConfig
import org.readera.openreadera.data.model.ReaderModuleId

/** Modal sheet allowing users to enable/disable modular reader bubbles and pick their docked edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderModulesSheet(
    isVisible: Boolean,
    config: ReaderLayoutConfig,
    onReadAloudVisible: (Boolean) -> Unit,
    onSetEnabled: (ReaderModuleId, Boolean) -> Unit,
    onMoveModule: (ReaderModuleId, DockEdge) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!isVisible) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DashboardCustomize,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Módulos de lectura",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = onReset) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Restablecer")
                }
            }

            ReaderModuleId.entries.forEach { moduleId ->
                val state = config.stateFor(moduleId)
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = moduleId.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Switch(
                                checked = state.enabled,
                                onCheckedChange = { checked ->
                                    // Keep at least Actions or Header enabled so the user can always reopen customization.
                                    if (!checked && moduleId == ReaderModuleId.ACTIONS && !config.stateFor(ReaderModuleId.HEADER).enabled) {
                                        return@Switch
                                    }
                                    onSetEnabled(moduleId, checked)
                                }
                            )
                        }
                        if (moduleId == ReaderModuleId.ACTIONS && state.enabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Leer en voz alta", modifier = Modifier.weight(1f))
                                Switch(checked = config.showReadAloud, onCheckedChange = onReadAloudVisible)
                            }
                        }
                        if (state.enabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                DockEdge.entries.forEach { edge ->
                                    FilterChip(
                                        selected = state.edge == edge,
                                        onClick = { onMoveModule(moduleId, edge) },
                                        label = { Text(edge.label) },
                                        modifier = Modifier.weight(1f)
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
