package com.acquiring.android

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

object DataUtils {
    /**
     * Decompresses a GZIP-compressed ByteArray into a String.
     * Returns the raw string if decompression fails (assuming it might be uncompressed).
     */
    fun decompress(data: ByteArray): String {
        val isGzip = data.size >= 2 &&
            data[0] == 0x1f.toByte() &&
            data[1] == 0x8b.toByte()
        if (!isGzip) return data.decodeToString()
        return try {
            GZIPInputStream(ByteArrayInputStream(data)).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            data.decodeToString()
        }
    }
}
