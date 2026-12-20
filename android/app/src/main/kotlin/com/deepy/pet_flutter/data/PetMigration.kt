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
    const val K_PENDING_ENABLE = "pending_overlay_enable"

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
        if (values.containsKey(K_PENDING_ENABLE)) remove += K_PENDING_ENABLE
        // Old builds kept the pet off with overlay_enabled=false; preserve that as 「不显示」.
        if (values.containsKey(K_OVERLAY)) {
            remove += K_OVERLAY
            if (values[K_OVERLAY] == false) updates[K_PACK] = "none"
        }
        return Plan(remove, updates)
    }
}
