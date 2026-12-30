package com.yourname.pdftoolkit.domain.operations

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/**
 * One line of text that can be drawn on the pages of [document].
 *
 * The standard Helvetica font only has Western European characters. Any other text (Cyrillic,
 * Turkish, Arabic, Hindi, Chinese, ...) is drawn by Android with the fonts of the device and
 * embedded as a vector form, so it stays sharp and can be selected.
 *
 * @param color ARGB color. The alpha value is only used for the text drawn by Android, which brings
 * its own transparency. For Helvetica the graphics state of the content stream applies.
 */
internal class PdfText(
    document: PDDocument,
    private val text: String,
    private val fontSize: Float,
    private val color: Int,
    bold: Boolean = false
) {
    private val font = if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA

    // Room around the text for accents and glyphs that reach over the edge
    private val margin = ceil(fontSize)

    private val form: PDFormXObject?

    /** Width of the text in points. */
    val width: Float

    init {
        val helveticaWidth = try {
            font.getStringWidth(text) / 1000 * fontSize
        } catch (e: IllegalArgumentException) {
            null // Helvetica has no glyph for one of the characters
        }

        if (helveticaWidth != null) {
            width = helveticaWidth
            form = null
        } else {
            val paint = Paint(
                Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
            )
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = fontSize
            paint.color = color
            width = paint.measureText(text)
            form = createForm(document, paint)
        }
    }

    private fun createForm(document: PDDocument, paint: Paint): PDFormXObject {
        val textPdf = PdfDocument()
        try {
            val pageWidth = ceil(width + 2 * margin).toInt()
            val pageHeight = ceil(fontSize + 2 * margin).toInt()
            val page = textPdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
            page.canvas.drawText(text, margin, pageHeight - margin, paint)
            textPdf.finishPage(page)

            val bytes = ByteArrayOutputStream()
            textPdf.writeTo(bytes)
            return PDDocument.load(bytes.toByteArray()).use {
                LayerUtility(document).importPageAsForm(it, 0)
            }
        } finally {
            textPdf.close()
        }
    }

    /**
     * Draw the text with the start of its baseline at ([x], [y]).
     */
    fun draw(contentStream: PDPageContentStream, x: Float, y: Float) {
        draw(contentStream, Matrix.getTranslateInstance(x, y))
    }

    /**
     * Draw the text with the start of its baseline at the origin of [matrix].
     */
    fun draw(contentStream: PDPageContentStream, matrix: Matrix) {
        if (form != null) {
            contentStream.saveGraphicsState()
            contentStream.transform(matrix)
            contentStream.transform(Matrix.getTranslateInstance(-margin, -margin))
            contentStream.drawForm(form)
            contentStream.restoreGraphicsState()
        } else {
            contentStream.setNonStrokingColor(Color.red(color), Color.green(color), Color.blue(color))
            contentStream.beginText()
            contentStream.setFont(font, fontSize)
            contentStream.setTextMatrix(matrix)
            contentStream.showText(text)
            contentStream.endText()
        }
    }
}
