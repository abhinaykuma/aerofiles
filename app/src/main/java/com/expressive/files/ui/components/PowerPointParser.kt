package com.expressive.files.ui.components

import androidx.core.net.toUri
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.compose.runtime.Immutable
import org.apache.poi.hslf.usermodel.HSLFPictureShape
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.hslf.usermodel.HSLFTable
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipFile

@Immutable
data class SlideBullet(
    val text: String,
    val level: Int = 0,
    val isBold: Boolean = false,
    val colorHex: String? = null
)

data class SlideData(
    val index: Int,
    val title: String,
    val bodyBlocks: List<SlideBullet>,
    val images: List<Bitmap>,
    val tables: List<List<List<String>>>,
    val bgColorHex: String?,
    val speakerNotes: String
)

data class PresentationDeck(
    val aspectRatio: Float,
    val slides: List<SlideData>,
    val isLegacyBinary: Boolean = false
)

/**
 * Android-native PowerPoint parser handling BOTH OOXML (.pptx ZIP+XML in exact presentation order)
 * and OLE2 legacy binary (.ppt HSLFSlideShow) cleanly without java.awt desktop graphics calls.
 */
object PowerPointParser {
    private const val MAX_DECK_BYTES = 48 * 1024 * 1024
    private const val MAX_IMAGE = 8 * 1024 * 1024

    private fun readImage(input: InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) return out.toByteArray()
            if (out.size() + size > MAX_IMAGE) return null
            out.write(buffer, 0, size)
        }
    }

    private fun parseLocal(file: File, decodeImages: Boolean): PresentationDeck {
        val owned = mutableListOf<Bitmap>()
        try {
            return if (WordDocumentParser.isZipHeader(file)) parsePptxZip(file, decodeImages, owned)
                else parseLegacyPptBinary(file, decodeImages, owned)
        } catch (error: Throwable) {
            owned.forEach { it.recycle() }
            throw error
        }
    }

    fun parsePresentation(
        filePath: String,
        decodeImages: Boolean = true,
        context: Context? = null
    ): PresentationDeck {
        if (filePath.startsWith("content://")) {
            val ctx = context
                ?: throw IllegalStateException("Context is required to read content:// presentation URIs")
            val uri = filePath.toUri()
            val tempFile = File.createTempFile("aeroppt_", ".tmp", ctx.cacheDir)
            return try {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Cannot open presentation URI")
                parseLocal(tempFile, decodeImages)
            } finally {
                tempFile.delete()
            }
        }

        val resolvedPath = if (filePath.startsWith("file://")) {
            filePath.toUri().path ?: filePath
        } else {
            filePath
        }
        val file = File(resolvedPath)
        if (!file.exists() || !file.canRead()) {
            throw IllegalStateException("Presentation file cannot be read")
        }
        return parseLocal(file, decodeImages)
    }

    private fun parsePptxZip(file: File, decodeImages: Boolean, owned: MutableList<Bitmap>): PresentationDeck {
        ZipFile(file).use { zip ->
            var aspect = 16f / 9f
            val presRels = mutableMapOf<String, String>()
            zip.getEntry("ppt/_rels/presentation.xml.rels")?.let { entry ->
                zip.getInputStream(entry).use { parseRels(it, presRels) }
            }

            val orderedSlideRIds = mutableListOf<String>()
            zip.getEntry("ppt/presentation.xml")?.let { presEntry ->
                zip.getInputStream(presEntry).use { stream ->
                    val p = Xml.newPullParser()
                    p.setInput(stream, "UTF-8")
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG) {
                            when (p.name.substringAfter(':')) {
                                "sldSz" -> {
                                    val cx = p.getAttributeValue(null, "cx")?.toFloatOrNull()
                                    val cy = p.getAttributeValue(null, "cy")?.toFloatOrNull()
                                    if (cx != null && cy != null && cy > 0f) {
                                        aspect = (cx / cy).coerceIn(1.1f, 2.2f)
                                    }
                                }
                                "sldId" -> {
                                    val rId = p.getAttributeValue(
                                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                        "id"
                                    ) ?: p.getAttributeValue(null, "r:id")
                                    if (!rId.isNullOrBlank()) orderedSlideRIds += rId
                                }
                            }
                        }
                        ev = p.next()
                    }
                }
            }

            val orderedPaths = if (orderedSlideRIds.isNotEmpty() && presRels.isNotEmpty()) {
                orderedSlideRIds.mapNotNull { rId ->
                    presRels[rId]?.removePrefix("/")?.let { target ->
                        if (target.startsWith("ppt/")) target else "ppt/$target"
                    }
                }
            } else {
                zip.entries().toList()
                    .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
                    .sortedBy { it.name.substringAfter("slide").substringBefore(".xml").toIntOrNull() ?: 0 }
                    .map { it.name }
            }

            val slides = orderedPaths.mapIndexedNotNull { idx, slidePath ->
                val slideEntry = zip.getEntry(slidePath) ?: return@mapIndexedNotNull null
                val slideFileName = slidePath.substringAfterLast('/')
                val relsPath = "ppt/slides/_rels/$slideFileName.rels"
                val slideRels = mutableMapOf<String, String>()
                zip.getEntry(relsPath)?.let { relsEntry ->
                    zip.getInputStream(relsEntry).use { parseRels(it, slideRels) }
                }

                val bitmaps = mutableListOf<Bitmap>()
                var notesText = ""
                slideRels.values.forEach { target ->
                    val clean = target.removePrefix("../").removePrefix("/").let {
                        if (it.startsWith("ppt/")) it else "ppt/$it"
                    }
                    when {
                        clean.contains("ppt/media/") -> {
                            if (decodeImages && owned.sumOf { it.allocationByteCount } < MAX_DECK_BYTES) {
                                zip.getEntry(clean)?.let { mEntry ->
                                    val bytes = zip.getInputStream(mEntry).use(::readImage) ?: return@let
                                    decodeSampledBitmap(bytes)?.let { bitmaps += it; owned += it }
                                }
                            }
                        }
                        clean.contains("notesSlide") -> {
                            zip.getEntry(clean)?.let { nEntry ->
                                notesText = zip.getInputStream(nEntry).use { extractNotesXmlText(it) }
                            }
                        }
                    }
                }

                zip.getInputStream(slideEntry).use { sStream ->
                    parseSinglePptxSlide(idx + 1, sStream, bitmaps, notesText)
                }
            }

            return PresentationDeck(aspectRatio = aspect, slides = slides, isLegacyBinary = false)
        }
    }

    private fun parseLegacyPptBinary(file: File, decodeImages: Boolean, owned: MutableList<Bitmap>): PresentationDeck {
        return FileInputStream(file).use { fis ->
            HSLFSlideShow(fis).use { ppt ->
                val aspect = 16f / 9f

                val slides = ppt.slides.mapIndexed { idx, slide ->
                    var title = ""
                    val blocks = mutableListOf<SlideBullet>()
                    val images = mutableListOf<Bitmap>()
                    val tables = mutableListOf<List<List<String>>>()

                    runCatching {
                        for (shape in slide.shapes) {
                            when (shape) {
                                is HSLFPictureShape -> {
                                    if (decodeImages && owned.sumOf { it.allocationByteCount } < MAX_DECK_BYTES) {
                                        val bytes = runCatching { shape.pictureData?.data }.getOrNull()
                                        if (bytes != null && bytes.size <= MAX_IMAGE) {
                                            decodeSampledBitmap(bytes)?.let { images += it; owned += it }
                                        }
                                    }
                                }
                                is HSLFTable -> {
                                    val tbl = mutableListOf<List<String>>()
                                    for (r in 0 until shape.numberOfRows) {
                                        val rowCells = mutableListOf<String>()
                                        for (c in 0 until shape.numberOfColumns) {
                                            val cellText = runCatching { shape.getCell(r, c)?.text?.trim() ?: "" }
                                                .getOrDefault("")
                                            rowCells += cellText
                                        }
                                        if (rowCells.any { it.isNotEmpty() }) tbl += rowCells
                                    }
                                    if (tbl.isNotEmpty()) tables += tbl
                                }
                                is HSLFTextShape -> {
                                    val paras = shape.textParagraphs
                                    val isPlaceholderTitle = runCatching {
                                        shape.placeholder?.name?.contains("TITLE", true) == true
                                    }.getOrDefault(false)
                                    for (para in paras) {
                                        val raw = para.textRuns.joinToString("") { it.rawText ?: "" }
                                            .replace('\r', ' ')
                                            .trim()
                                        if (raw.isEmpty()) continue
                                        val isBold = para.textRuns.any { runCatching { it.isBold }.getOrDefault(false) }
                                        val level = para.indentLevel.coerceIn(0, 4)
                                        if ((isPlaceholderTitle || title.isBlank()) && title.isBlank() && level == 0) {
                                            title = raw
                                        } else {
                                            blocks += SlideBullet(text = raw, level = level, isBold = isBold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val speakerNotes = runCatching {
                        slide.notes?.shapes
                            ?.filterIsInstance<HSLFTextShape>()
                            ?.mapNotNull { it.text?.trim()?.takeIf { t -> t.isNotEmpty() } }
                            ?.joinToString("\n")
                            .orEmpty()
                    }.getOrDefault("")

                    SlideData(
                        index = idx + 1,
                        title = title.ifBlank { "Slide ${idx + 1}" },
                        bodyBlocks = blocks,
                        images = images,
                        tables = tables,
                        bgColorHex = null,
                        speakerNotes = speakerNotes
                    )
                }

                PresentationDeck(aspectRatio = aspect, slides = slides, isLegacyBinary = true)
            }
        }
    }

    private fun parseSinglePptxSlide(
        slideNumber: Int,
        stream: InputStream,
        images: List<Bitmap>,
        notes: String
    ): SlideData {
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var ev = parser.eventType

        var title = ""
        val blocks = mutableListOf<SlideBullet>()
        val tables = mutableListOf<List<List<String>>>()
        var bgHex: String? = null

        var inBg = false
        var inSp = false
        var isTitleShape = false
        var inParagraph = false
        var inRun = false
        var paraLevel = 0
        var runBold = false
        var paraBold = false
        var runColor: String? = null
        var paraColor: String? = null

        var inTable = false
        var inRow = false
        var inCell = false
        val currentTable = mutableListOf<MutableList<String>>()
        val currentRow = mutableListOf<String>()
        val cellBuf = StringBuilder()
        val paraBuf = StringBuilder()

        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "bg" -> inBg = true
                        "srgbClr" -> {
                            val v = parser.getAttributeValue(null, "val")
                            if (inBg && bgHex == null && !v.isNullOrBlank()) {
                                bgHex = v
                            } else if (inRun && !v.isNullOrBlank()) {
                                runColor = v
                            }
                        }
                        "sp" -> {
                            inSp = true
                            isTitleShape = false
                        }
                        "ph" -> if (inSp) {
                            val t = parser.getAttributeValue(null, "type") ?: ""
                            if (t == "title" || t == "ctrTitle") isTitleShape = true
                        }
                        "tbl" -> {
                            inTable = true
                            currentTable.clear()
                        }
                        "tr" -> if (inTable) {
                            inRow = true
                            currentRow.clear()
                        }
                        "tc" -> if (inRow) {
                            inCell = true
                            cellBuf.clear()
                        }
                        "p" -> if (inSp || inCell) {
                            inParagraph = true
                            paraLevel = 0
                            paraBold = false
                            paraColor = null
                            paraBuf.clear()
                        }
                        "pPr" -> if (inParagraph) {
                            paraLevel = parser.getAttributeValue(null, "lvl")?.toIntOrNull()?.coerceIn(0, 4) ?: 0
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            runBold = false
                            runColor = null
                        }
                        "rPr" -> if (inRun) {
                            val b = parser.getAttributeValue(null, "b")
                            if (b == "1" || b == "true") {
                                runBold = true
                                paraBold = true
                            }
                        }
                        "t" -> if (inParagraph) {
                            paraBuf.append(parser.nextText())
                            if (runColor != null && paraColor == null) paraColor = runColor
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "bg" -> inBg = false
                        "r" -> inRun = false
                        "p" -> if (inParagraph) {
                            inParagraph = false
                            val line = paraBuf.toString().trim()
                            if (line.isNotEmpty()) {
                                if (inCell) {
                                    if (cellBuf.isNotEmpty()) cellBuf.append(" ")
                                    cellBuf.append(line)
                                } else if (isTitleShape && title.isBlank()) {
                                    title = line
                                } else {
                                    blocks += SlideBullet(
                                        text = line,
                                        level = paraLevel,
                                        isBold = paraBold,
                                        colorHex = paraColor
                                    )
                                }
                            }
                        }
                        "tc" -> if (inCell) {
                            inCell = false
                            currentRow += cellBuf.toString().trim()
                        }
                        "tr" -> if (inRow) {
                            inRow = false
                            if (currentRow.isNotEmpty()) currentTable += currentRow.toMutableList()
                        }
                        "tbl" -> if (inTable) {
                            inTable = false
                            if (currentTable.isNotEmpty()) tables += currentTable.map { it.toList() }
                        }
                        "sp" -> inSp = false
                    }
                }
            }
            ev = parser.next()
        }

        if (title.isBlank() && blocks.isNotEmpty()) {
            title = blocks.removeAt(0).text
        }

        return SlideData(
            index = slideNumber,
            title = title.ifBlank { "Slide $slideNumber" },
            bodyBlocks = blocks,
            images = images,
            tables = tables,
            bgColorHex = bgHex,
            speakerNotes = notes
        )
    }

    private fun parseRels(stream: InputStream, out: MutableMap<String, String>) {
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && parser.name.endsWith("Relationship")) {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    out[id] = target
                }
            }
            ev = parser.next()
        }
    }

    private fun extractNotesXmlText(stream: InputStream): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && parser.name.substringAfter(':') == "t") {
                val txt = parser.nextText().trim()
                if (txt.isNotEmpty() && !txt.all { it.isDigit() }) {
                    sb.append(txt).append(' ')
                }
            }
            ev = parser.next()
        }
        return sb.toString().trim()
    }

    private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
