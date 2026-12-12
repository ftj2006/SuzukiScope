package com.suzukiscope.core.layout

import com.suzukiscope.core.field.FieldDefinition
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A picked field in a [SavedLayout]: its row and slot, or a null row when it's parked. */
@Serializable
data class LayoutField(val id: String, val row: Int? = null, val slot: Int? = null)

/** A named dashboard: its rows and its picked fields in order. Limits, scales, names and recording stay shared by all. */
@Serializable
data class SavedLayout(val name: String, val config: AutoLayoutConfig, val fields: List<LayoutField>)

/**
 * The named dashboards and which one is in use. The one in use is edited in place (in the field registry and its
 * [AutoLayoutConfig]), so its entry here is only brought up to date by [capture], when switching away from it.
 */
@Serializable
data class SavedLayouts(val layouts: List<SavedLayout>, val active: String) {
    val names: List<String> get() = layouts.map { it.name }

    /** Every field any layout uses, so none is dropped as unused while another layout is showing. */
    val fieldIds: Set<String> get() = layouts.flatMapTo(HashSet()) { layout -> layout.fields.map { it.id } }

    fun get(name: String): SavedLayout? = layouts.firstOrNull { it.name == name }

    /** Stores the dashboard as it stands now under the active name. */
    fun capture(config: AutoLayoutConfig, fields: List<FieldDefinition>): SavedLayouts {
        val current = SavedLayout(active, config, fields.filter { it.enabled }.map { LayoutField(it.id, it.autoRow, it.autoSlot) })
        return copy(layouts = layouts.map { if (it.name == active) current else it })
    }

    /** [name] tidied, or null when it's blank or taken by a layout other than [except]. */
    fun validName(name: String, except: String? = null): String? =
        name.trim().take(MAX_NAME).trim().takeIf { wanted ->
            wanted.isNotEmpty() && names.none { it != except && it.equals(wanted, ignoreCase = true) }
        }

    /** Adds a copy of the active layout as [name] and makes it the active one; [capture] first. */
    fun addCopy(name: String): SavedLayouts? {
        val added = validName(name) ?: return null
        val source = get(active) ?: return null
        return copy(layouts = layouts + source.copy(name = added), active = added)
    }

    fun renameActive(name: String): SavedLayouts? {
        val renamed = validName(name, except = active) ?: return null
        return copy(layouts = layouts.map { if (it.name == active) it.copy(name = renamed) else it }, active = renamed)
    }

    /** Removes the active layout and moves to its neighbour; null when it's the only one. */
    fun deleteActive(): SavedLayouts? {
        if (layouts.size < 2) return null
        val index = layouts.indexOfFirst { it.name == active }
        val left = layouts.filterNot { it.name == active }
        return copy(layouts = left, active = left[(index - 1).coerceIn(left.indices)].name)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val DEFAULT_NAME = "Daily"
        const val MAX_NAME = 20
        private val json = Json { ignoreUnknownKeys = true }

        /** One layout: whatever the dashboard holds now. */
        fun initial(): SavedLayouts = SavedLayouts(listOf(SavedLayout(DEFAULT_NAME, AutoLayoutConfig(), emptyList())), DEFAULT_NAME)

        /** Null when the text isn't a usable set (no layouts, or the active one missing). */
        fun fromJson(text: String): SavedLayouts? =
            runCatching { json.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.get(it.active) != null }
    }
}
