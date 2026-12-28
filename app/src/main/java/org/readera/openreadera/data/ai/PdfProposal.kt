package org.readera.openreadera.data.ai

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.io.File
import org.json.JSONObject

data class PdfProposal private constructor(
    val page: Int, val type: String, val content: String, val target: Int,
    val x: Int, val y: Int, val width: Int, val height: Int
) {
    companion object {
        fun parse(j: JSONObject, count: Int) = PdfProposal(
            j.getInt("pagina"), j.getString("tipo"), j.getString("contenido").trim(), j.getInt("destino"),
            j.getInt("x"), j.getInt("y"), j.getInt("ancho"), j.getInt("alto")
        ).also {
            require(it.page in 1..count && it.type in listOf("texto", "imagen", "referencia", "tinta"))
            require(it.x in 0..999 && it.y in 0..999 && it.width in 1..1000-it.x && it.height in 1..1000-it.y)
            require(it.content.length <= 4000 && (it.type == "imagen" || it.content.isNotBlank()))
            if (it.type == "referencia") require(it.target in 1..count)
            if (it.type == "tinta") it.points()
        }
    }

    private fun points() = content.split(" ").map { pair ->
        val values = pair.split(",").map { it.toInt().also { n -> require(n in 0..1000) } }
        require(values.size == 2)
        values[0] to values[1]
    }.also { require(it.size in 2..500) }

    fun save(context: Context, path: String, image: Uri?): File {
        PDFBoxResourceLoader.init(context)
        val folder = File(context.filesDir, "imported").apply { mkdirs() }
        val source = File(path)
        PDDocument.load(source).use { doc ->
            require(!doc.isEncrypted && doc.signatureDictionaries.isEmpty())
            val sheet = doc.getPage(page - 1)
            require(sheet.rotation == 0)
            val box = sheet.cropBox
            val left = box.lowerLeftX + box.width * x / 1000f
            val top = box.upperRightY - box.height * y / 1000f
            val w = box.width * width / 1000f
            val h = box.height * height / 1000f
            PDPageContentStream(doc, sheet, PDPageContentStream.AppendMode.APPEND, true, true).use { out ->
                when (type) {
                    "imagen" -> {
                        val resolver = context.contentResolver
                        val uri = requireNotNull(image)
                        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                        require(opts.outWidth > 0 && opts.outHeight > 0)
                        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 2048)
                            opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
                        opts.inJustDecodeBounds = false
                        val bitmap = requireNotNull(resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) })
                        try {
                            val scale = minOf(w / bitmap.width, h / bitmap.height)
                            out.drawImage(LosslessFactory.createFromImage(doc, bitmap), left, top - bitmap.height * scale, bitmap.width * scale, bitmap.height * scale)
                        } finally { bitmap.recycle() }
                    }
                    "tinta" -> {
                        out.setLineWidth(1.5f)
                        out.setStrokingColor(20, 85, 180)
                        points().forEachIndexed { index, (px, py) ->
                            val a = left + w * px / 1000f
                            val b = top - h * py / 1000f
                            if (index == 0) out.moveTo(a, b) else out.lineTo(a, b)
                        }
                        out.stroke()
                    }
                    else -> {
                        val font = PDType1Font.HELVETICA
                        val lines = content.lines()
                        val size = minOf(13f, h / (1.25f * lines.size), w * 1000f / lines.maxOf { font.getStringWidth(it) })
                        require(size >= 6f)
                        if (type == "referencia") {
                            val link = PDAnnotationLink()
                            link.rectangle = PDRectangle(left, top - h, w, h)
                            link.destination = PDPageFitDestination().apply { setPage(doc.getPage(target - 1)) }
                            sheet.annotations.add(link)
                            out.setNonStrokingColor(20, 85, 180)
                        }
                        out.beginText()
                        out.setFont(font, size)
                        out.newLineAtOffset(left, top - size)
                        lines.forEach { out.showText(it); out.newLineAtOffset(0f, -1.25f * size) }
                        out.endText()
                    }
                }
            }
            val output = File.createTempFile(source.nameWithoutExtension.take(48) + "-Axiom-", ".pdf", folder)
            try {
                doc.save(output)
                PDDocument.load(output).use { check(it.numberOfPages == doc.numberOfPages) }
                return output
            } catch (e: Exception) { output.delete(); throw e }
        }
    }
}
