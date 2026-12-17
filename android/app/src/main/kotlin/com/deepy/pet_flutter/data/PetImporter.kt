package com.deepy.pet_flutter.data

import android.content.Context
import android.graphics.BitmapFactory
import com.deepy.pet_flutter.pet.PetPack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Import validation failures, mirroring dsh-go's messages. */
sealed class ImportError(val detail: String = "") : Exception() {
    class NotZip : ImportError()
    class NoPack : ImportError()
    class BadPack(detail: String) : ImportError(detail)
    class MissingSheet(val name: String) : ImportError(name)
    class BadSheet(val name: String) : ImportError(name)
    class TooLarge : ImportError()
    class Storage : ImportError()
}

sealed class ImportResult {
    data class Done(val entry: PetEntry, val replaced: Boolean) : ImportResult()
    data class Failed(val error: ImportError) : ImportResult()
}

/** Validates and installs a pet zip (pack.json + PNG sheets at the archive root). */
object PetImporter {
    private const val MAX_FILES = 64
    private const val MAX_TOTAL_BYTES = 64 * 1024 * 1024
    private const val MAX_PNG_SIDE = 4096
    private val ID_RE = Regex("[a-z0-9][a-z0-9._-]{0,63}")

    /** Validates bytes only (no disk); useful in JVM tests. Returns the pack and its PNG sizes. */
    fun inspect(bytes: ByteArray): Pair<PetPack, Map<String, Pair<Int, Int>>> {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0
        val zip = try {
            ZipInputStream(bytes.inputStream())
        } catch (_: Exception) {
            throw ImportError.NotZip()
        }
        try {
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) { zip.closeEntry(); continue }
                val name = e.name
                if (name.contains('/') || name.contains('\\') || name.startsWith(".") || name.contains("..")) {
                    throw ImportError.TooLarge()
                }
                if (entries.size >= MAX_FILES) throw ImportError.TooLarge()
                val data = readLimited(zip, MAX_TOTAL_BYTES - total) ?: throw ImportError.TooLarge()
                total += data.size
                entries[name] = data
                zip.closeEntry()
            }
        } catch (e: ImportError) {
            throw e
        } catch (_: Exception) {
            throw ImportError.NotZip()
        } finally {
            try { zip.close() } catch (_: Exception) {}
        }
        if (entries.isEmpty()) throw ImportError.NotZip()
        val packBytes = entries["pack.json"] ?: throw ImportError.NoPack()
        val pack = try {
            PetPack.parse(packBytes.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw ImportError.BadPack(e.message ?: "bad pack.json")
        }
        if (!ID_RE.matches(pack.id)) throw ImportError.BadPack("bad id")
        if (pack.id in PetLibrary.BUILTIN_IDS) throw ImportError.BadPack("reserved id")
        val sheets = pack.animations.values.map { it.sheet }.distinct()
        val sizes = LinkedHashMap<String, Pair<Int, Int>>()
        for (name in sheets) {
            val data = entries[name] ?: throw ImportError.MissingSheet(name)
            if (data.size < 8 || !isPng(data)) throw ImportError.BadSheet(name)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            try {
                BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            } catch (_: Exception) {
                throw ImportError.BadSheet(name)
            }
            val w = opts.outWidth
            val h = opts.outHeight
            if (w <= 0 || h <= 0 || w > MAX_PNG_SIDE || h > MAX_PNG_SIDE) throw ImportError.BadSheet(name)
            for (anim in pack.animations.values.filter { it.sheet == name }) {
                val cellsW = minOf(anim.cols, anim.cells) * anim.frameW
                val cellsH = anim.rows * anim.frameH
                if (cellsW > w || cellsH > h || anim.cols < 1 || cellsW <= 0 || cellsH <= 0) {
                    throw ImportError.BadSheet(name)
                }
            }
            sizes[name] = w to h
        }
        return pack to sizes
    }

    /**
     * Imports [input] as a pet pack. Any previously imported pack with the same id is replaced.
     * Returns the installed entry.
     */
    fun import(context: Context, input: InputStream): ImportResult = try {
        val bytes = readAllLimited(input, MAX_TOTAL_BYTES) ?: throw ImportError.TooLarge()
        val (pack, _) = inspect(bytes)
        val dir = File(context.filesDir, "pets")
        if (!dir.isDirectory && !dir.mkdirs()) throw ImportError.Storage()
        val target = File(dir, pack.id)
        val replaced = target.exists()
        val tmp = File(dir, ".import-${System.nanoTime()}")
        try {
            if (!tmp.mkdirs()) throw ImportError.Storage()
            val zip = ZipInputStream(bytes.inputStream())
            zip.use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    val out = File(tmp, e.name)
                    if (out.parentFile != tmp) throw ImportError.TooLarge()
                    out.outputStream().use { o -> z.copyTo(o) }
                }
            }
            if (target.exists() && !target.deleteRecursively()) throw ImportError.Storage()
            if (!tmp.renameTo(target)) throw ImportError.Storage()
        } catch (e: ImportError) {
            tmp.deleteRecursively()
            throw e
        } catch (_: Exception) {
            tmp.deleteRecursively()
            throw ImportError.Storage()
        }
        val entry = PetEntry(pack.id, pack.name.ifBlank { pack.id }, false, pack)
        ImportResult.Done(entry, replaced)
    } catch (e: ImportError) {
        ImportResult.Failed(e)
    } catch (_: Exception) {
        ImportResult.Failed(ImportError.Storage())
    }

    private fun isPng(b: ByteArray): Boolean {
        if (b.size < 8) return false
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) if (b[i] != sig[i]) return false
        return true
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readAllLimited(input: InputStream, limit: Int): ByteArray? = try {
        input.use { readLimited(it, limit) }
    } catch (_: Exception) {
        null
    }
}
