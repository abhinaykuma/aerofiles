package com.expressive.files

import com.expressive.files.data.exactImageSize
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class TargetSizeTest {
    private fun resize(bytes: ByteArray, size: Int, webp: Boolean = false) =
        ByteArrayOutputStream().apply { exactImageSize(bytes, size.toLong(), webp, this) }.toByteArray()

    @Test fun growsFourToTenKiBAndPreservesDecodedPixels() {
        val jpeg = ByteArrayOutputStream().apply {
            ImageIO.write(BufferedImage(12, 12, BufferedImage.TYPE_INT_RGB), "jpg", this)
        }.toByteArray()
        val four = resize(jpeg, 4096)
        for (size in listOf(4096, 4097, 4098, 4099, 10240, 132000)) {
            val result = resize(four, size)
            assertEquals(size, result.size)
            assertEquals(0xff000000.toInt(), ImageIO.read(result.inputStream()).getRGB(0, 0))
        }
        assertThrows(IllegalArgumentException::class.java) { resize(four, 4000) }
    }

    @Test fun webpUsesAnEvenChunkAndUpdatesRiffSize() {
        val bytes = java.util.Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA")
        val output = resize(bytes, 10240, true)
        assertEquals(10240, output.size)
        val buffer = java.nio.ByteBuffer.wrap(output).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(output.size - 8, buffer.getInt(4))
        assertArrayEquals(bytes.copyOfRange(8, bytes.size), output.copyOfRange(8, bytes.size))
        assertEquals(output.size - bytes.size - 8, buffer.getInt(bytes.size + 4))
    }
}
