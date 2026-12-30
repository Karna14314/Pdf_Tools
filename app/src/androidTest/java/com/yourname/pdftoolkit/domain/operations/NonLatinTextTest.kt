package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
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

/**
 * Text that the standard Helvetica font cannot encode must still end up in the PDF.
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

    private fun watermark(text: String) = runBlocking {
        output.delete()
        PdfWatermarker().addWatermark(
            context,
            Uri.fromFile(input),
            Uri.fromFile(output),
            WatermarkConfig(WatermarkType.Text(text, rotation = 0f))
        )
    }

    @Test
    fun watermark_keepsNonLatinText() {
        for (text in listOf("ОБРАЗЕЦ", "GİZLİ", "ΑΝΤΙΓΡΑΦΟ", "机密文件")) {
            val result = watermark(text)
            assertTrue("$text: ${result.errorMessage}", result.success)
            PDDocument.load(output).use {
                assertEquals(listOf(text, text), readLines(it))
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
    fun signature_keepsNonLatinName() {
        val signature = SignatureData(
            listOf(SignaturePath(listOf(SignaturePoint(0f, 0f), SignaturePoint(100f, 50f))))
        )
        val result = runBlocking {
            PdfSigner(context).addSignature(
                Uri.fromFile(input),
                Uri.fromFile(output),
                signature,
                SignaturePlacement(pageIndex = 0, x = 100f, y = 300f),
                SignatureExtras(addName = true, name = "Иван Петров")
            )
        }
        assertTrue(result.errorMessage, result.success)
        PDDocument.load(output).use {
            assertEquals(listOf("Иван Петров"), readLines(it))
        }
    }
}
