package com.expressive.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RealFileRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun classifyFileName_handlesImagesDocsArchivesAndMixedCase() {
        assertEquals(FileCategory.IMAGES, RealFileRepository.classifyFileName("IMG_001.JPG"))
        assertEquals(FileCategory.IMAGES, RealFileRepository.classifyFileName("icon.svg"))
        assertEquals(FileCategory.VIDEOS, RealFileRepository.classifyFileName("clip.mkv"))
        assertEquals(FileCategory.AUDIO, RealFileRepository.classifyFileName("track.flac"))
        assertEquals(FileCategory.PDFS, RealFileRepository.classifyFileName("invoice.pdf"))
        assertEquals(FileCategory.WORD, RealFileRepository.classifyFileName("notes.docx"))
        assertEquals(FileCategory.EXCEL, RealFileRepository.classifyFileName("sheet.xlsx"))
        assertEquals(FileCategory.PPT, RealFileRepository.classifyFileName("deck.pptx"))
        assertEquals(FileCategory.APKS, RealFileRepository.classifyFileName("aerofiles.apk"))
        assertEquals(FileCategory.ARCHIVES, RealFileRepository.classifyFileName("backup.7z"))
        assertEquals(FileCategory.DOCUMENTS, RealFileRepository.classifyFileName("readme.md"))
        assertEquals(FileCategory.ALL, RealFileRepository.classifyFileName("unknown.xyz"))
    }

    @Test
    fun partialFingerprintAndSha256_detectLargeDifferenceQuickly() {
        val a = tempFolder.newFile("largeA.bin")
        val b = tempFolder.newFile("largeB.bin")
        val c = tempFolder.newFile("largeC.bin")

        val dataA = ByteArray(100_000) { (it % 251).toByte() }
        val dataB = dataA.copyOf()
        // Mutate byte right at the tail window (> 16 KB file triggers head/mid/tail 4KB reads)
        val dataC = dataA.copyOf().apply { this[lastIndex - 10] = (this[lastIndex - 10] + 1).toByte() }

        a.writeBytes(dataA)
        b.writeBytes(dataB)
        c.writeBytes(dataC)

        val fpA = RealFileRepository.computePartialFingerprint(a, a.length())
        val fpB = RealFileRepository.computePartialFingerprint(b, b.length())
        val fpC = RealFileRepository.computePartialFingerprint(c, c.length())

        assertEquals(64, fpA.length)
        assertEquals(fpA, fpB)
        assertNotEquals(fpA, fpC)

        assertEquals(RealFileRepository.computeSha256(a), RealFileRepository.computeSha256(b))
        assertNotEquals(RealFileRepository.computeSha256(a), RealFileRepository.computeSha256(c))
    }
}
