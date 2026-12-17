package com.deepy.pet_flutter.data

/**
 * Pure, idempotent migration plan for preferences written by older standalone builds.
 * Applied once before the first effective read in the activity or service.
 */
object PetMigration {
    const val DEFAULT_PACK = "deepy-whale"
    const val K_ALWAYS_SHOW = "always_show"
    const val K_PACK = "pack_id"
    const val K_OVERLAY = "overlay_enabled"

    data class Plan(
        val removeKeys: Set<String> = emptySet(),
        val updates: Map<String, Any?> = emptyMap(),
    ) {
        val changed: Boolean get() = removeKeys.isNotEmpty() || updates.isNotEmpty()
    }

    /** What to change for [values]; running it on the result again is a no-op. */
    fun plan(values: Map<String, Any?>): Plan {
        val remove = LinkedHashSet<String>()
        val updates = LinkedHashMap<String, Any?>()
        if (values.containsKey(K_ALWAYS_SHOW)) remove += K_ALWAYS_SHOW
        if (values[K_PACK] == "none") {
            updates[K_PACK] = DEFAULT_PACK
            updates[K_OVERLAY] = false
        }
        return Plan(remove, updates)
    }
}
