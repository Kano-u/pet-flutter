package com.deepy.pet_flutter.data

import android.content.Context
import com.deepy.pet_flutter.R
import com.deepy.pet_flutter.pet.PetPack
import java.io.File

/** A selectable pet: a bundled pack or an imported one in filesDir/pets/<id>. */
data class PetEntry(
    val id: String,
    val name: String,
    val builtin: Boolean,
    val pack: PetPack?,
)

/** Lists bundled and imported packs, and resolves sheet paths for PetSprites. */
object PetLibrary {
    val BUILTIN_IDS = listOf("deepy-whale", "whale-girl", "pink-fish")

    fun nameFor(context: Context, id: String): String = when (id) {
        "deepy-whale" -> context.getString(R.string.pet_deepy)
        "whale-girl" -> context.getString(R.string.pet_whale_girl)
        "pink-fish" -> context.getString(R.string.pet_pink_fish)
        else -> id
    }

    fun isBuiltin(id: String): Boolean = id in BUILTIN_IDS

    /** All selectable pets; broken imported packs are skipped. */
    fun list(context: Context): List<PetEntry> = buildList {
        for (id in BUILTIN_IDS) add(PetEntry(id, nameFor(context, id), true, load(context, id)))
        val dir = File(context.filesDir, "pets")
        dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name }?.forEach { d ->
            val pack = load(context, d.name)
            if (pack != null) add(PetEntry(d.name, pack.name.ifBlank { d.name }, false, pack))
        }
    }

    fun load(context: Context, id: String): PetPack? = try {
        val text = if (isBuiltin(id)) {
            context.assets.open("pets/$id/pack.json").use { it.readBytes().toString(Charsets.UTF_8) }
        } else {
            val f = File(context.filesDir, "pets/$id/pack.json")
            if (!f.isFile) null else f.readText()
        }
        text?.let { PetPack.parse(it) }
    } catch (_: Exception) {
        null
    }

    /** Identity callback for PetSprites' asset lookup: assets/pets/<id>/<name> first, filesDir fallback. */
    fun assetPath(path: String): String = path

    fun deleteImported(context: Context, id: String): Boolean {
        if (isBuiltin(id)) return false
        return File(context.filesDir, "pets/$id").deleteRecursively()
    }
}
