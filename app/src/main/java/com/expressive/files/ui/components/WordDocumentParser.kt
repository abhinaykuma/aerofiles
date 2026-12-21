package com.expressive.files.ui.components

import androidx.core.graphics.scale
import androidx.core.net.toUri
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Xml
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.usermodel.Paragraph
import org.apache.poi.hwpf.usermodel.Range
import org.apache.poi.hwpf.usermodel.TableIterator
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Android-native Word parser handling BOTH OOXML (.docx ZIP+XML) and OLE2 legacy binary (.doc HWPF),
 * outputting clean Material You HTML5 with responsive tables and embedded base64 images.
 */
object WordDocumentParser {

    private const val MAX_IMAGE_DIM_PX = 1080
    private const val MAX_PASSTHROUGH_IMAGE_BYTES = 512 * 1024
    private const val MAX_TOTAL_IMAGE_B64_CHARS = 10 * 1024 * 1024

    fun parseToHtml(
        filePath: String,
        bgHex: String,
        cardHex: String,
        textHex: String,
        accentHex: String,
        context: Context? = null,
        contentUri: String? = null
    ): String {
        var tempStaged: File? = null
        val file = if (!filePath.startsWith("content://") && File(filePath).let { it.exists() && it.canRead() }) {
            File(filePath)
        } else {
            val uri = if (filePath.startsWith("content://")) {
                filePath.toUri()
            } else {
                contentUri?.let { it.toUri() }
                    ?: throw IllegalStateException("File cannot be read")
            }
            val ctx = context ?: throw IllegalStateException("Context required to open content URI")
            val staged = File.createTempFile("word_parse_", ".tmp", ctx.cacheDir)
            tempStaged = staged
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(staged).use { out -> ins.copyTo(out) }
            } ?: throw IllegalStateException("Cannot open Word document stream")
            staged
        }

        try {
            val bodyHtml = if (isZipHeader(file)) {
                parseDocxZipToBodyHtml(file)
            } else {
                parseLegacyDocToBodyHtml(file)
            }

            return buildMaterialHtml(bgHex, cardHex, textHex, accentHex, bodyHtml)
        } finally {
            tempStaged?.let { runCatching { it.delete() } }
        }
    }

    private fun parseDocxZipToBodyHtml(file: File): String {
        ZipFile(file).use { zip ->
            val relsMap = mutableMapOf<String, String>()
            zip.getEntry("word/_rels/document.xml.rels")?.let { entry ->
                zip.getInputStream(entry).use { parseRelationships(it, relsMap) }
            }

            val mediaDataUris = mutableMapOf<String, String>()
            var totalB64Chars = 0
            relsMap.forEach { (rId, target) ->
                if (totalB64Chars >= MAX_TOTAL_IMAGE_B64_CHARS) return@forEach
                val cleanTarget = target.removePrefix("/").let {
                    if (it.startsWith("word/")) it else "word/$it"
                }
                zip.getEntry(cleanTarget)?.let { mediaEntry ->
                    if (mediaEntry.size > 16L * 1024 * 1024) return@let
                    val bytes = zip.getInputStream(mediaEntry).use { it.readBytes() }
                    val ext = cleanTarget.substringAfterLast('.', "png").lowercase()
                    val mime = when (ext) {
                        "jpg", "jpeg" -> "image/jpeg"
                        "webp" -> "image/webp"
                        "gif" -> "image/gif"
                        "bmp" -> "image/bmp"
                        else -> "image/png"
                    }
                    encodeBoundedImageDataUri(bytes, mime)?.let { dataUri ->
                        mediaDataUris[rId] = dataUri
                        totalB64Chars += dataUri.length
                    }
                }
            }

            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalStateException("Missing word/document.xml in OOXML package")

            return zip.getInputStream(docEntry).use { parseWordDocumentXml(it, mediaDataUris) }
        }
    }

    private fun parseLegacyDocToBodyHtml(file: File): String {
        // Handle HTML/RTF files saved with a .doc extension gracefully if not OLE2
        val headerSample = runCatching {
            file.inputStream().use { ins ->
                val buf = ByteArray(64)
                val n = ins.read(buf)
                if (n > 0) String(buf, 0, n, Charsets.UTF_8).trimStart() else ""
            }
        }.getOrDefault("")

        if (headerSample.startsWith("<html", true) || headerSample.startsWith("<!doctype", true)) {
            return file.readText()
        }

        return FileInputStream(file).use { fis ->
            HWPFDocument(fis).use { doc ->
                val range: Range = doc.range
                val sb = StringBuilder()

                // Collect embedded pictures at the top or end if available cleanly (downsampled to prevent OOM)
                val picDataUris = runCatching {
                    doc.picturesTable.allPictures.take(12).mapNotNull { pic ->
                        val bytes = pic.content ?: return@mapNotNull null
                        if (bytes.isEmpty()) return@mapNotNull null
                        val mime = pic.mimeType?.takeIf { it.startsWith("image/") } ?: "image/png"
                        encodeBoundedImageDataUri(bytes, mime)
                    }
                }.getOrDefault(emptyList())

                val numParagraphs = range.numParagraphs()
                var idx = 0
                val tableIterator = runCatching { TableIterator(range) }.getOrNull()
                val nextTable = { if (tableIterator != null && tableIterator.hasNext()) tableIterator.next() else null }
                var pendingTable = runCatching { nextTable() }.getOrNull()

                while (idx < numParagraphs) {
                    val p = range.getParagraph(idx)
                    if (pendingTable != null && p.isInTable && p.startOffset >= pendingTable.startOffset && p.endOffset <= pendingTable.endOffset) {
                        sb.append("<div class='table-wrap'><table>")
                        for (r in 0 until pendingTable.numRows()) {
                            val row = pendingTable.getRow(r)
                            sb.append("<tr>")
                            for (c in 0 until row.numCells()) {
                                val cell = row.getCell(c)
                                val cellText = escapeHtml(cleanWordControlChars(cell.text()))
                                sb.append("<td>$cellText</td>")
                            }
                            sb.append("</tr>")
                        }
                        sb.append("</table></div>")
                        while (idx < numParagraphs && range.getParagraph(idx).endOffset <= pendingTable.endOffset) {
                            idx++
                        }
                        pendingTable = runCatching { nextTable() }.getOrNull()
                        continue
                    }

                    renderHwpfParagraph(p, sb)
                    idx++
                }

                if (picDataUris.isNotEmpty()) {
                    sb.append("<div class='media-strip'>")
                    picDataUris.take(12).forEach { uri ->
                        sb.append("<img src='$uri' />")
                    }
                    sb.append("</div>")
                }

                sb.toString().ifBlank { "<p>Empty Word document.</p>" }
            }
        }
    }

    private fun renderHwpfParagraph(p: Paragraph, sb: StringBuilder) {
        val runHtml = StringBuilder()
        var maxHalfPoints = 22 // 11pt default
        for (cIdx in 0 until p.numCharacterRuns()) {
            val cr = p.getCharacterRun(cIdx)
            val txt = cleanWordControlChars(cr.text())
            if (txt.isEmpty()) continue
            maxHalfPoints = maxOf(maxHalfPoints, cr.fontSize)
            var span = escapeHtml(txt).replace("\n", "<br/>")
            if (cr.underlineCode != 0) span = "<u>$span</u>"
            if (cr.isItalic) span = "<em>$span</em>"
            if (cr.isBold) span = "<strong>$span</strong>"
            runHtml.append(span)
        }
        val content = runHtml.toString().trim()
        if (content.isEmpty()) return

        val align = when (p.justification.toInt()) {
            1 -> "center"
            2 -> "right"
            3 -> "justify"
            else -> "left"
        }
        val ptSize = maxHalfPoints / 2
        when {
            ptSize >= 20 -> sb.append("<h1 style='text-align:$align'>$content</h1>")
            ptSize >= 16 -> sb.append("<h2 style='text-align:$align'>$content</h2>")
            p.isInList -> sb.append("<div class='li' style='text-align:$align'>• $content</div>")
            else -> sb.append("<p style='text-align:$align'>$content</p>")
        }
    }

    private fun parseWordDocumentXml(stream: InputStream, mediaUris: Map<String, String>): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var ev = parser.eventType

        var inParagraph = false
        var inRun = false
        var inTable = false
        var inRow = false
        var inCell = false

        var bold = false
        var italic = false
        var underline = false
        var colorHex: String? = null
        var highlightCss: String? = null

        var pStyle = ""
        var pAlign = "left"
        var isListItem = false
        var listLevel = 0
        var delDepth = 0
        var moveFromDepth = 0
        var fallbackDepth = 0
        val pBuffer = StringBuilder()

        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "del" -> delDepth++
                        "moveFrom" -> moveFromDepth++
                        "Fallback" -> fallbackDepth++
                    }
                    if (delDepth > 0 || moveFromDepth > 0 || fallbackDepth > 0) {
                        ev = parser.next()
                        continue
                    }
                    when (tag) {
                        "tbl" -> {
                            inTable = true
                            sb.append("<div class='table-wrap'><table>")
                        }
                        "tr" -> if (inTable) {
                            inRow = true
                            sb.append("<tr>")
                        }
                        "tc" -> if (inRow) {
                            inCell = true
                            sb.append("<td>")
                        }
                        "p" -> {
                            inParagraph = true
                            pStyle = ""
                            pAlign = "left"
                            isListItem = false
                            listLevel = 0
                            pBuffer.clear()
                        }
                        "pStyle" -> if (inParagraph) {
                            pStyle = attrVal(parser, "val") ?: ""
                        }
                        "jc" -> if (inParagraph) {
                            pAlign = when (attrVal(parser, "val")?.lowercase()) {
                                "center" -> "center"
                                "right", "end" -> "right"
                                "both", "distribute" -> "justify"
                                else -> "left"
                            }
                        }
                        "numPr" -> if (inParagraph) isListItem = true
                        "ilvl" -> if (inParagraph && isListItem) {
                            listLevel = attrVal(parser, "val")?.toIntOrNull()?.coerceIn(0, 5) ?: 0
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            bold = false
                            italic = false
                            underline = false
                            colorHex = null
                            highlightCss = null
                        }
                        "b" -> if (inRun) {
                            val v = attrVal(parser, "val")
                            bold = v != "0" && v != "false"
                        }
                        "i" -> if (inRun) {
                            val v = attrVal(parser, "val")
                            italic = v != "0" && v != "false"
                        }
                        "u" -> if (inRun) {
                            val v = attrVal(parser, "val")
                            underline = v != "none"
                        }
                        "color" -> if (inRun) {
                            val v = attrVal(parser, "val")
                            if (!v.isNullOrBlank() && !v.equals("auto", true)) colorHex = v
                        }
                        "highlight" -> if (inRun) {
                            highlightCss = mapHighlightColor(attrVal(parser, "val"))
                        }
                        "t" -> if (inRun) {
                            val txt = escapeHtml(parser.nextText())
                            val cssParts = buildList {
                                colorHex?.let { add("color:#$it") }
                                highlightCss?.let { add("background:$it;padding:0 3px;border-radius:4px") }
                            }
                            val styleAttr = if (cssParts.isEmpty()) "" else " style='${cssParts.joinToString(";")}'"
                            var span = "<span$styleAttr>$txt</span>"
                            if (underline) span = "<u>$span</u>"
                            if (italic) span = "<em>$span</em>"
                            if (bold) span = "<strong>$span</strong>"
                            pBuffer.append(span)
                        }
                        "br" -> if (inParagraph) pBuffer.append("<br/>")
                        "tab" -> if (inParagraph) pBuffer.append("&nbsp;&nbsp;&nbsp;&nbsp;")
                        "blip" -> {
                            val rId = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "embed"
                            ) ?: parser.getAttributeValue(null, "r:embed")
                            val uri = rId?.let { mediaUris[it] }
                            if (uri != null) {
                                pBuffer.append("<img src='$uri' />")
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "del" -> if (delDepth > 0) {
                            delDepth--
                            ev = parser.next()
                            continue
                        }
                        "moveFrom" -> if (moveFromDepth > 0) {
                            moveFromDepth--
                            ev = parser.next()
                            continue
                        }
                        "Fallback" -> if (fallbackDepth > 0) {
                            fallbackDepth--
                            ev = parser.next()
                            continue
                        }
                    }
                    if (delDepth > 0 || moveFromDepth > 0 || fallbackDepth > 0) {
                        ev = parser.next()
                        continue
                    }
                    when (tag) {
                        "r" -> inRun = false
                        "p" -> if (inParagraph) {
                            inParagraph = false
                            val content = pBuffer.toString()
                            if (content.isNotBlank()) {
                                val styleAttr = if (pAlign != "left") " style='text-align:$pAlign'" else ""
                                val el = when {
                                    pStyle.contains("Heading1", true) || pStyle == "Title" -> "<h1$styleAttr>$content</h1>"
                                    pStyle.contains("Heading2", true) || pStyle == "Subtitle" -> "<h2$styleAttr>$content</h2>"
                                    pStyle.contains("Heading3", true) -> "<h3$styleAttr>$content</h3>"
                                    pStyle.contains("Heading4", true) -> "<h4$styleAttr>$content</h4>"
                                    pStyle.contains("Heading5", true) -> "<h5$styleAttr>$content</h5>"
                                    pStyle.contains("Heading6", true) -> "<h6$styleAttr>$content</h6>"
                                    isListItem -> {
                                        val indentPx = 14 + (listLevel * 18)
                                        "<div class='li' style='margin-left:${indentPx}px;text-align:$pAlign'>• $content</div>"
                                    }
                                    else -> "<p$styleAttr>$content</p>"
                                }
                                sb.append(el)
                            }
                        }
                        "tc" -> if (inCell) {
                            inCell = false
                            sb.append("</td>")
                        }
                        "tr" -> if (inRow) {
                            inRow = false
                            sb.append("</tr>")
                        }
                        "tbl" -> if (inTable) {
                            inTable = false
                            sb.append("</table></div>")
                        }
                    }
                }
            }
            ev = parser.next()
        }
        return sb.toString().ifBlank { "<p>Empty Word document.</p>" }
    }

    private fun buildMaterialHtml(
        bgHex: String,
        cardHex: String,
        textHex: String,
        accentHex: String,
        bodyHtml: String
    ): String = """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=4.0, user-scalable=yes" />
          <style>
            * { box-sizing: border-box; }
            body {
              background: $bgHex;
              color: $textHex;
              font-family: -apple-system, Roboto, sans-serif;
              font-size: 16px;
              line-height: 1.65;
              margin: 0;
              padding: 14px 14px 48px 14px;
              word-wrap: break-word;
            }
            .doc {
              background: $cardHex;
              border-radius: 24px;
              padding: 20px;
              max-width: 100%;
            }
            h1 { font-size: 24px; color: $accentHex; margin: 14px 0 8px 0; line-height: 1.3; }
            h2 { font-size: 20px; margin: 12px 0 6px 0; line-height: 1.35; }
            h3 { font-size: 18px; margin: 10px 0 6px 0; }
            h4, h5, h6 { font-size: 16px; margin: 8px 0 4px 0; }
            p { margin: 8px 0; }
            .li { margin: 6px 0; }
            img { max-width: 100%; height: auto; border-radius: 14px; margin: 10px 0; display: block; }
            .table-wrap { width: 100%; overflow-x: auto; margin: 14px 0; border-radius: 12px; }
            table { width: 100%; border-collapse: collapse; font-size: 14px; min-width: 320px; }
            td { border: 1px solid rgba(128,128,128,0.32); padding: 8px 10px; vertical-align: top; }
            tr:first-child td { font-weight: 600; background: rgba(128,128,128,0.12); }
          </style>
        </head>
        <body><div class="doc">$bodyHtml</div></body>
        </html>
    """.trimIndent()

    private fun parseRelationships(stream: InputStream, out: MutableMap<String, String>) {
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

    private fun attrVal(parser: XmlPullParser, name: String): String? =
        parser.getAttributeValue(null, name)
            ?: parser.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", name)
            ?: parser.getAttributeValue(null, "w:$name")

    private fun mapHighlightColor(name: String?): String? = when (name?.lowercase()) {
        "yellow" -> "rgba(253, 216, 53, 0.35)"
        "green" -> "rgba(102, 187, 106, 0.35)"
        "cyan" -> "rgba(38, 198, 218, 0.35)"
        "magenta" -> "rgba(236, 64, 122, 0.30)"
        "blue" -> "rgba(66, 165, 245, 0.30)"
        "red" -> "rgba(239, 83, 80, 0.30)"
        "lightgray", "lightGray" -> "rgba(158, 158, 158, 0.30)"
        else -> null
    }

    private fun cleanWordControlChars(raw: String): String =
        raw.replace("\u0007", "").replace("\r", "\n")

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun encodeBoundedImageDataUri(
        rawBytes: ByteArray,
        fallbackMime: String,
        maxDimPx: Int = MAX_IMAGE_DIM_PX
    ): String? = runCatching {
        if (rawBytes.isEmpty()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val outW = bounds.outWidth
        val outH = bounds.outHeight
        if (outW <= 0 || outH <= 0) {
            if (rawBytes.size <= MAX_PASSTHROUGH_IMAGE_BYTES) {
                return@runCatching "data:$fallbackMime;base64,${Base64.encodeToString(rawBytes, Base64.NO_WRAP)}"
            }
            return@runCatching null
        }

        if (maxOf(outW, outH) <= maxDimPx && rawBytes.size <= MAX_PASSTHROUGH_IMAGE_BYTES) {
            return@runCatching "data:$fallbackMime;base64,${Base64.encodeToString(rawBytes, Base64.NO_WRAP)}"
        }

        var sample = 1
        while (maxOf(outW, outH) / sample > maxDimPx * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return@runCatching null

        var scaled: Bitmap? = null
        try {
            val working = if (maxOf(decoded.width, decoded.height) > maxDimPx) {
                val ratio = maxDimPx.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                decoded.scale(targetW, targetH, true).also { scaled = it }
            } else {
                decoded
            }

            val usePng = working.hasAlpha() && fallbackMime == "image/png"
            val outMime = if (usePng) "image/png" else "image/jpeg"
            val compressFmt = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val baos = ByteArrayOutputStream()
            working.compress(compressFmt, 82, baos)
            val compact = baos.toByteArray()
            "data:$outMime;base64,${Base64.encodeToString(compact, Base64.NO_WRAP)}"
        } finally {
            val scaledBmp = scaled
            if (scaledBmp != null && scaledBmp != decoded && !scaledBmp.isRecycled) {
                scaledBmp.recycle()
            }
            if (!decoded.isRecycled) {
                decoded.recycle()
            }
        }
    }.getOrNull()

    internal fun isZipHeader(file: File): Boolean = runCatching {
        file.inputStream().use { ins ->
            val b0 = ins.read()
            val b1 = ins.read()
            b0 == 'P'.code && b1 == 'K'.code
        }
    }.getOrDefault(false)
}
