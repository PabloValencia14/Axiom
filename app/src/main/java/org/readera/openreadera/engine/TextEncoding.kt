package org.readera.openreadera.engine

import java.io.File
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Detects a BOM, then valid UTF-8, and otherwise falls back to Windows-1252. */
internal object TextEncoding {
    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

    fun openReader(file: File): Reader {
        val head = ByteArray(3)
        val count = file.inputStream().use { it.read(head) }
        val (charset, bomLength) = when {
            count >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
            count >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            count >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            isUtf8(file) -> Charsets.UTF_8 to 0
            else -> WINDOWS_1252 to 0
        }
        val input = file.inputStream()
        try {
            repeat(bomLength) { input.read() }
            return input.bufferedReader(charset)
        } catch (error: Exception) {
            input.close()
            throw error
        }
    }

    private fun isUtf8(file: File): Boolean {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            InputStreamReader(file.inputStream().buffered(), decoder).use { reader ->
                val buffer = CharArray(8192)
                while (reader.read(buffer) >= 0) Unit
            }
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }
}
