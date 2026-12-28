package com.expressive.files.data

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun fitsImageTarget(size: Int, target: Long, webp: Boolean): Boolean {
    val gap = target - size
    return gap == 0L || (gap > 0 && (!webp || (gap >= 8 && gap % 2 == 0L)))
}

// Write padding inside the image container without allocating a target-sized buffer.
internal fun exactImageSize(bytes: ByteArray, target: Long, webp: Boolean, out: OutputStream) {
    require(target <= Int.MAX_VALUE && fitsImageTarget(bytes.size, target, webp)) {
        "Cannot fit this image at the requested size. Try a larger target."
    }
    var gap = target.toInt() - bytes.size
    if (gap == 0) return out.write(bytes)
    val zeros = ByteArray(8192)
    fun pad(length: Int) {
        var left = length
        while (left > 0) {
            val count = minOf(left, zeros.size)
            out.write(zeros, 0, count)
            left -= count
        }
    }
    if (webp) {
        // WebP readers skip unknown RIFF chunks. The chunk header occupies eight bytes.
        fun littleEndian(n: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()
        require(bytes.size >= 12 && bytes.decodeToString(0, 4) == "RIFF" && bytes.decodeToString(8, 12) == "WEBP")
        out.write(bytes, 0, 4)
        out.write(littleEndian(target.toInt() - 8))
        out.write(bytes, 8, bytes.size - 8)
        out.write("JUNK".encodeToByteArray())
        out.write(littleEndian(gap - 8))
        pad(gap - 8)
    } else {
        // JPEG COM lengths include the length field. Use marker fill bytes for 1–3 bytes.
        val end = bytes.size - 2
        require(end >= 2 && bytes[end] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
        out.write(bytes, 0, end)
        while (gap >= 4) {
            val length = minOf(65535, gap - 2)
            out.write(0xff)
            out.write(0xfe)
            out.write(length shr 8)
            out.write(length and 255)
            pad(length - 2)
            gap -= length + 2
        }
        repeat(gap) { out.write(0xff) }
        out.write(bytes, end, 2)
    }
}
