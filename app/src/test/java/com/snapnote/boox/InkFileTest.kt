package com.snapnote.boox

import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InkFileTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = temp.root

    @Test fun originalNotesAndClearing() {
        DataOutputStream(File(dir, "ink.bin").outputStream()).use { out ->
            out.writeInt(1)
            out.writeInt(2)
            out.writeFloat(2.5f)
            out.writeFloat(3000f)
        }
        assertArrayEquals(floatArrayOf(2.5f, 3000f), InkFile.load(dir).single(), 0f)
        val lines = listOf(floatArrayOf(1f, 2f, 3f, 4f), floatArrayOf(50f, 70f))
        assertTrue(InkFile.save(dir, lines))
        val restored = InkFile.load(dir)
        lines.indices.forEach { assertArrayEquals(lines[it], restored[it], 0f) }
        assertTrue(InkFile.save(dir, emptyList()))
        assertTrue(InkFile.load(dir).isEmpty())
    }

    @Test fun failedSaveKeepsLastGoodFile() {
        val dot = floatArrayOf(20f, 10f)
        assertTrue(InkFile.save(dir, listOf(dot)))
        assertFalse(InkFile.save(dir, listOf(dot, floatArrayOf(4f))))
        assertFalse(File(dir, "ink.tmp").exists())
        assertArrayEquals(dot, InkFile.load(dir).single(), 0f)
    }

    @Test fun saveCannotRecreateDeletedNote() {
        val deleted = File(dir, "gone")
        assertFalse(InkFile.save(deleted, emptyList()))
        assertFalse(deleted.exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun badCountsAreRejectedBeforeAllocation() {
        DataOutputStream(File(dir, "ink.bin").outputStream()).use { it.writeInt(Int.MAX_VALUE) }
        InkFile.load(dir)
    }
}
