package `in`.bipul.contacts.formats

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Turns a file's bytes into text: byte-order marks, UTF-16 (Outlook's "Unicode" CSV), UTF-8, else the file's own charset or Windows-1252. */
internal object TextDecoding {

    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        utf16WithoutBom(bytes)?.let { return String(bytes, it) }
        strictUtf8(bytes)?.let { return it }
        val declared = Regex("(?i)CHARSET=\"?([A-Za-z0-9_\\-]+)").find(String(bytes, StandardCharsets.ISO_8859_1))
            ?.groupValues?.get(1)
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
        return String(bytes, declared?.takeIf { it != StandardCharsets.UTF_8 } ?: Charset.forName("windows-1252"))
    }

    /** UTF-16 text without a BOM still shows itself: every other byte of ASCII text is 0. */
    private fun utf16WithoutBom(bytes: ByteArray): Charset? {
        val n = minOf(bytes.size, 512) and 1.inv()
        if (n < 8) return null
        var evenZeros = 0
        var oddZeros = 0
        for (i in 0 until n) if (bytes[i] == 0.toByte()) if (i % 2 == 0) evenZeros++ else oddZeros++
        return when {
            oddZeros > n / 4 && evenZeros <= oddZeros / 8 -> StandardCharsets.UTF_16LE
            evenZeros > n / 4 && oddZeros <= evenZeros / 8 -> StandardCharsets.UTF_16BE
            else -> null
        }
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
