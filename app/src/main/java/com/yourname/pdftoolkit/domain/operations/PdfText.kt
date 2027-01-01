package com.yourname.pdftoolkit.domain.operations

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDTransparencyGroupAttributes
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/**
 * One or more lines of text that can be drawn on the pages of [document].
 *
 * The standard Helvetica font only has Western European characters. Any other text (Cyrillic,
 * Turkish, Arabic, Hindi, Telugu, Chinese, ...) is drawn by Android with the fonts of the device
 * and embedded as a single vector form, so it stays sharp, can be selected, and only embeds each
 * font subset once per block.
 *
 * @param color ARGB color. The alpha value is only used for the text drawn by Android, which brings
 * its own transparency. For Helvetica the graphics state of the content stream applies. Callers
 * that apply opacity via `PDExtendedGraphicsState` should pass an opaque color to avoid applying
 * alpha twice.
 */
internal class PdfText(
    document: PDDocument,
    private val lines: List<String>,
    private val fontSize: Float,
    private val color: Int,
    bold: Boolean = false,
    private val lineHeight: Float = fontSize * 1.2f
) {
    constructor(
        document: PDDocument,
        text: String,
        fontSize: Float,
        color: Int,
        bold: Boolean = false,
        lineHeight: Float = fontSize * 1.2f
    ) : this(document, splitLines(text), fontSize, color, bold, lineHeight)

    private val font = if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA

    // Room around the text for accents and glyphs that reach over the edge
    private val margin = ceil(fontSize)
    private var bottomMargin = margin
    private val extraLinesHeight = if (lines.size > 1) (lines.size - 1) * lineHeight else 0f

    private val form: PDFormXObject?

    /** Width of the widest line in points. */
    val width: Float

    /** Total height of the text block in points. */
    val height: Float = if (lines.isEmpty()) 0f else fontSize + extraLinesHeight

    init {
        if (lines.isEmpty()) {
            width = 0f
            form = null
        } else {
            val helveticaWidths = lines.map { line ->
                try {
                    font.getStringWidth(line) / 1000f * fontSize
                } catch (e: IllegalArgumentException) {
                    null // Helvetica has no glyph for one of the characters
                }
            }

            if (helveticaWidths.all { it != null }) {
                width = helveticaWidths.filterNotNull().maxOrNull() ?: 0f
                form = null
            } else {
                val paint = Paint(
                    Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
                )
                paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                paint.textSize = fontSize
                paint.color = color
                width = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
                form = createForm(document, paint)
            }
        }
    }

    private fun createForm(document: PDDocument, paint: Paint): PDFormXObject {
        val textPdf = PdfDocument()
        try {
            val fm = paint.fontMetrics
            val topMargin = maxOf(margin, ceil(-fm.top))
            bottomMargin = maxOf(margin, ceil(fm.bottom))

            val pageWidth = ceil(width + 2 * margin).toInt().coerceAtLeast(1)
            val pageHeight = ceil(fontSize + extraLinesHeight + topMargin + bottomMargin)
                .toInt()
                .coerceAtLeast(1)
            val page = textPdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
            val lastBaseline = pageHeight - bottomMargin
            lines.forEachIndexed { index, line ->
                val baseline = lastBaseline - (lines.size - 1 - index) * lineHeight
                page.canvas.drawText(line, margin, baseline, paint)
            }
            textPdf.finishPage(page)

            val bytes = ByteArrayOutputStream()
            textPdf.writeTo(bytes)
            val textForm = PDDocument.load(bytes.toByteArray()).use {
                LayerUtility(document).importPageAsForm(it, 0)
            }
            // Android sets its own opacity inside the form, which would replace the opacity of the
            // page. For a transparency group the opacity of the page applies to the whole form.
            textForm.cosObject.setItem(COSName.GROUP, PDTransparencyGroupAttributes())
            return textForm
        } finally {
            textPdf.close()
        }
    }

    /**
     * Draw the text with the start of the first line's baseline at ([x], [y]).
     */
    fun draw(contentStream: PDPageContentStream, x: Float, y: Float) {
        draw(contentStream, Matrix.getTranslateInstance(x, y))
    }

    /**
     * Draw the text with the start of the first line's baseline at the origin of [matrix].
     */
    fun draw(contentStream: PDPageContentStream, matrix: Matrix) {
        if (lines.isEmpty()) return
        if (form != null) {
            contentStream.saveGraphicsState()
            contentStream.transform(matrix)
            contentStream.transform(Matrix.getTranslateInstance(-margin, -(bottomMargin + extraLinesHeight)))
            contentStream.drawForm(form)
            contentStream.restoreGraphicsState()
        } else {
            contentStream.setNonStrokingColor(
                Color.red(color) / 255f,
                Color.green(color) / 255f,
                Color.blue(color) / 255f
            )
            lines.forEachIndexed { index, line ->
                val lineMatrix = if (index == 0) {
                    matrix
                } else {
                    Matrix.concatenate(matrix, Matrix.getTranslateInstance(0f, -index * lineHeight))
                }
                contentStream.beginText()
                contentStream.setFont(font, fontSize)
                contentStream.setTextMatrix(lineMatrix)
                contentStream.showText(line)
                contentStream.endText()
            }
        }
    }

    companion object {
        internal fun splitLines(text: String): List<String> = text.split("\r\n", "\n", "\r")
    }
}
