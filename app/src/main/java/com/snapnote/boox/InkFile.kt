package com.snapnote.boox

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** The original ink.bin format. One writer per note, with a same-directory atomic rename. */
internal object InkFile {
    fun save(dir: File, strokes: List<FloatArray>): Boolean {
        val tmp = File(dir, "ink.tmp")
        return try {
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeInt(strokes.size)
                for (s in strokes) {
                    require(s.size >= 2 && s.size % 2 == 0)
                    out.writeInt(s.size)
                    for (v in s) out.writeFloat(v)
                }
            }
            tmp.renameTo(File(dir, "ink.bin"))
        } catch (_: Exception) {
            false
        } finally {
            tmp.delete()
        }
    }

    fun load(dir: File): List<FloatArray> {
        val file = File(dir, "ink.bin")
        if (!file.exists()) return emptyList()
        return DataInputStream(file.inputStream().buffered()).use { input ->
            // Reject invalid counts before allocating. Each stroke has at least one x,y pair.
            var remaining = file.length() - 4
            val count = input.readInt()
            require(count >= 0 && count <= remaining / 12)
            List(count) {
                val size = input.readInt()
                require(size >= 2 && size % 2 == 0 && size <= (remaining - 4) / 4)
                remaining -= 4L * (size + 1L)
                FloatArray(size) { input.readFloat().also { v -> require(v.isFinite()) } }
            }
        }
    }
}
