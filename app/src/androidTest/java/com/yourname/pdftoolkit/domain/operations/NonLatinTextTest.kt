package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Text that the standard Helvetica font cannot encode must still end up in the PDF,
 * with matching opacity, single-subset multi-line embedding, and selectable text across scripts.
 */
@RunWith(AndroidJUnit4::class)
class NonLatinTextTest {

    private lateinit var context: Context
    private lateinit var input: File
    private lateinit var output: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        input = File.createTempFile("input", ".pdf", context.cacheDir)
        output = File.createTempFile("output", ".pdf", context.cacheDir)
        PDDocument().use {
            it.addPage(PDPage())
            it.addPage(PDPage())
            it.save(input)
        }
    }

    @After
    fun tearDown() {
        input.delete()
        output.delete()
    }

    // Fonts share glyphs between some Chinese characters and radicals, NFKC makes them equal again
    private fun readLines(document: PDDocument) =
        Normalizer.normalize(PDFTextStripper().getText(document), Normalizer.Form.NFKC)
            .lines()
            .filter { it.isNotBlank() }

    private fun watermark(text: String, opacity: Float = 0.3f) = runBlocking {
        output.delete()
        PdfWatermarker().addWatermark(
            context,
            Uri.fromFile(input),
            Uri.fromFile(output),
            WatermarkConfig(WatermarkType.Text(text, rotation = 0f), opacity = opacity)
        )
    }

    private fun darkestPixelLuminance(pdfFile: File): Int {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var darkest = 255
                        for (y in 0 until bitmap.height) {
                            for (x in 0 until bitmap.width) {
                                val pixel = bitmap.getPixel(x, y)
                                val lum = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                                if (lum < darkest) darkest = lum
                            }
                        }
                        return darkest
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    @Test
    fun watermark_keepsNonLatinText() {
        for (text in listOf("ОБРАЗЕЦ", "GİZLİ", "ΑΝΤΙΓΡΑΦΟ", "机密文件", "गोपनीय", "గోప్యమైన", "سري")) {
            val result = watermark(text)
            assertTrue("$text: ${result.errorMessage}", result.success)
            PDDocument.load(output).use {
                val lines = readLines(it)
                assertEquals("Unexpected extracted text for $text: $lines", listOf(text, text), lines)
            }
        }
    }

    @Test
    fun watermark_usesHelveticaWhenPossible() {
        assertTrue(watermark("Café – CONFIDENTIAL").success)
        PDDocument.load(output).use {
            assertEquals("Helvetica-Bold", it.getPage(0).resources.let { r -> r.getFont(r.fontNames.first()).name })
            assertFalse(it.getPage(0).resources.xObjectNames.any())
        }
    }

    @Test
    fun watermark_nonLatinOpacityMatchesLatin() {
        assertTrue(watermark("SAMPLE", opacity = 0.3f).success)
        val latinDarkest = darkestPixelLuminance(output)

        assertTrue(watermark("ОБРАЗЕЦ", opacity = 0.3f).success)
        val cyrillicDarkest = darkestPixelLuminance(output)

        // Ensure the embedded form does not bake a second alpha value < 1
        PDDocument.load(output).use { doc ->
            val resources = doc.getPage(0).resources
            val formName = resources.xObjectNames.first()
            val form = resources.getXObject(formName) as PDFormXObject
            val formExtStates = form.resources?.extGStateNames ?: emptyList()
            for (gsName in formExtStates) {
                val gs = form.resources.getExtGState(gsName)
                val nonStrokingAlpha = gs.nonStrokingAlphaConstant
                if (nonStrokingAlpha != null) {
                    assertEquals("Form should remain opaque so outer opacity applies once", 1f, nonStrokingAlpha, 0.01f)
                }
            }
        }

        // Gray 128 at 30% over white ~= 217; double-applied 9% would be ~= 244.
        assertTrue("Latin darkest=$latinDarkest should be near 217", latinDarkest in 200..230)
        assertTrue("Cyrillic darkest=$cyrillicDarkest should match Latin=$latinDarkest", abs(cyrillicDarkest - latinDarkest) <= 10)
    }

    @Test
    fun multiLineNonLatinText_embedsFormOnce() {
        val oneLine = File.createTempFile("oneline", ".pdf", context.cacheDir)
        val fiveLines = File.createTempFile("fivelines", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    PdfText(doc, listOf("Привет мир"), 16f, Color.BLACK).draw(cs, 50f, 700f)
                }
                doc.save(oneLine)
            }
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    PdfText(
                        doc,
                        listOf("Привет мир", "Вторая строка", "Третья строка", "Четвертая строка", "Пятая строка"),
                        16f,
                        Color.BLACK
                    ).draw(cs, 50f, 700f)
                }
                doc.save(fiveLines)
                assertEquals(1, page.resources.xObjectNames.count())
            }
            val ratio = fiveLines.length().toDouble() / oneLine.length().toDouble()
            assertTrue("5-line non-Latin PDF should reuse one form (ratio=$ratio)", ratio < 2.0)
        } finally {
            oneLine.delete()
            fiveLines.delete()
        }
    }

    @Test
    fun helveticaMultiLine_drawsAllLinesWithoutFormXObject() {
        val multi = File.createTempFile("latin_multi", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                val text = PdfText(doc, PdfText.splitLines("Line 1\r\nLine 2\nLine 3"), 12f, Color.BLACK)
                assertTrue(text.width > 0f)
                assertEquals(12f + 2 * (12f * 1.2f), text.height, 0.01f)
                PDPageContentStream(doc, page).use { cs ->
                    text.draw(cs, 50f, 700f)
                }
                assertFalse(page.resources.xObjectNames.any())
                doc.save(multi)
            }
            PDDocument.load(multi).use { doc ->
                assertEquals(listOf("Line 1", "Line 2", "Line 3"), readLines(doc))
            }
        } finally {
            multi.delete()
        }
    }

    @Test
    fun signature_keepsNonLatinNameAndLocalizedDate() {
        val signature = SignatureData(
            listOf(SignaturePath(listOf(SignaturePoint(0f, 0f), SignaturePoint(100f, 50f))))
        )
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
            val result = runBlocking {
                PdfSigner(context).addSignature(
                    Uri.fromFile(input),
                    Uri.fromFile(output),
                    signature,
                    SignaturePlacement(pageIndex = 0, x = 100f, y = 300f),
                    SignatureExtras(addName = true, name = "Иван Петров", addDate = true, dateFormat = "dd MMMM yyyy")
                )
            }
            assertTrue(result.errorMessage, result.success)
            PDDocument.load(output).use {
                val lines = readLines(it)
                assertEquals(2, lines.size)
                assertEquals("Иван Петров", lines[0])
                assertTrue("Expected localized date line, got: ${lines[1]}", lines[1].startsWith("Date:"))
            }
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
