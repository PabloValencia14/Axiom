package org.readera.openreadera.data.model

import java.util.Locale

/** Screen edge where a modular reader bubble can be docked. */
enum class DockEdge(val label: String) {
    TOP("Arriba"),
    BOTTOM("Abajo"),
    LEFT("Izquierda"),
    RIGHT("Derecha");

    val isHorizontal: Boolean
        get() = this == TOP || this == BOTTOM
}

/** Independently toggleable and dockable reader chrome modules. */
enum class ReaderModuleId(val label: String, val shortLabel: String) {
    HEADER("Título y volver", "Título"),
    ACTIONS("Acciones rápidas", "Acciones"),
    PROGRESS("Progreso y páginas", "Progreso"),
    QUICK_TOOLS("Herramientas rápidas", "Herramientas"),
    NARRATION("Narración", "Narración")
}

data class ReaderModuleState(
    val id: ReaderModuleId,
    val edge: DockEdge,
    val enabled: Boolean = true,
    val order: Int = 0,
    /** Normalized position along the docked edge: 0f = start (left/top), 0.5f = center, 1f = end (right/bottom). */
    val edgeOffset: Float = 0.5f
)

/** Persistent modular reader layout defining which bubbles are active, their edge, and their slide position. */
data class ReaderLayoutConfig(
    val modules: List<ReaderModuleState> = defaultModules(),
    val showReadAloud: Boolean = true
) {
    fun stateFor(id: ReaderModuleId): ReaderModuleState =
        modules.firstOrNull { it.id == id }
            ?: defaultModules().first { it.id == id }

    fun enabledModulesOn(edge: DockEdge): List<ReaderModuleState> =
        modules
            .filter { it.enabled && it.edge == edge }
            .sortedBy { it.order }

    fun moveModule(
        id: ReaderModuleId,
        targetEdge: DockEdge,
        targetOffset: Float = stateFor(id).edgeOffset
    ): ReaderLayoutConfig {
        val safeOffset = targetOffset.coerceIn(0f, 1f)
        val maxOrder = modules.filter { it.edge == targetEdge && it.id != id }
            .maxOfOrNull { it.order } ?: -1
        return copy(
            modules = modules.map { m ->
                if (m.id == id) m.copy(edge = targetEdge, order = maxOrder + 1, edgeOffset = safeOffset)
                else m
            }
        )
    }

    fun setEnabled(id: ReaderModuleId, enabled: Boolean): ReaderLayoutConfig =
        copy(
            modules = modules.map { m ->
                if (m.id == id) m.copy(enabled = enabled) else m
            }
        )

    fun serialize(): String = modules.joinToString(";") { m ->
        val off = String.format(Locale.US, "%.3f", m.edgeOffset.coerceIn(0f, 1f))
        val visibility = if (m.id == ReaderModuleId.ACTIONS && !showReadAloud) ":0" else ""
        "${m.id.name}:${m.edge.name}:${if (m.enabled) 1 else 0}:${m.order}:$off$visibility"
    }

    companion object {
        fun defaultModules(): List<ReaderModuleState> = listOf(
            ReaderModuleState(ReaderModuleId.HEADER, DockEdge.TOP, enabled = true, order = 0, edgeOffset = 0.5f),
            ReaderModuleState(ReaderModuleId.ACTIONS, DockEdge.TOP, enabled = true, order = 1, edgeOffset = 0.5f),
            ReaderModuleState(ReaderModuleId.PROGRESS, DockEdge.BOTTOM, enabled = true, order = 0, edgeOffset = 0.5f),
            ReaderModuleState(ReaderModuleId.QUICK_TOOLS, DockEdge.BOTTOM, enabled = true, order = 1, edgeOffset = 0.5f),
            ReaderModuleState(ReaderModuleId.NARRATION, DockEdge.BOTTOM, enabled = true, order = 2, edgeOffset = 0.5f)
        )

        fun default(): ReaderLayoutConfig = ReaderLayoutConfig(defaultModules())

        fun deserialize(raw: String?): ReaderLayoutConfig {
            if (raw.isNullOrBlank()) return default()
            val byId = defaultModules().associateBy { it.id }.toMutableMap()
            var showReadAloud = true
            raw.split(';').forEach { entry ->
                val parts = entry.split(':')
                if (parts.size < 4) return@forEach
                val id = runCatching { ReaderModuleId.valueOf(parts[0]) }.getOrNull() ?: return@forEach
                val edge = runCatching { DockEdge.valueOf(parts[1]) }.getOrNull() ?: return@forEach
                if (id == ReaderModuleId.ACTIONS) showReadAloud = parts.getOrNull(5) != "0"
                val enabled = parts[2] == "1"
                val order = parts[3].toIntOrNull() ?: byId[id]?.order ?: 0
                val edgeOffset = parts.getOrNull(4)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.5f
                byId[id] = ReaderModuleState(
                    id = id,
                    edge = edge,
                    enabled = enabled,
                    order = order,
                    edgeOffset = edgeOffset
                )
            }
            return ReaderLayoutConfig(ReaderModuleId.entries.map { byId.getValue(it) }, showReadAloud)
        }
    }
}

data class DockSnapTarget(
    val edge: DockEdge,
    /** Normalized position along the target edge (0f..1f). */
    val edgeOffset: Float
)

/** Pure magnetic edge-snapping math with hysteresis and full-edge sliding. */
object DockSnapMath {
    fun nearestEdge(
        pointerX: Float,
        pointerY: Float,
        containerWidth: Float,
        containerHeight: Float,
        currentEdge: DockEdge,
        hysteresis: Float = 0.06f
    ): DockEdge = snap(pointerX, pointerY, containerWidth, containerHeight, currentEdge, hysteresis).edge

    fun snap(
        pointerX: Float,
        pointerY: Float,
        containerWidth: Float,
        containerHeight: Float,
        currentEdge: DockEdge,
        hysteresis: Float = 0.06f
    ): DockSnapTarget {
        if (containerWidth <= 1f || containerHeight <= 1f) return DockSnapTarget(currentEdge, 0.5f)
        val nx = (pointerX / containerWidth).coerceIn(0f, 1f)
        val ny = (pointerY / containerHeight).coerceIn(0f, 1f)

        val distances = mapOf(
            DockEdge.TOP to ny,
            DockEdge.BOTTOM to (1f - ny),
            DockEdge.LEFT to nx,
            DockEdge.RIGHT to (1f - nx)
        )
        val adjusted = distances.mapValues { (edge, dist) ->
            if (edge == currentEdge) (dist - hysteresis).coerceAtLeast(0f) else dist
        }
        val edge = adjusted.minByOrNull { it.value }?.key ?: currentEdge
        val offset = if (edge.isHorizontal) nx else ny
        return DockSnapTarget(edge, offset.coerceIn(0f, 1f))
    }
}
