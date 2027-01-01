package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * The invisible text of a searchable PDF must have every letter that the OCR found,
 * otherwise searching for the word finds nothing.
 */
@RunWith(AndroidJUnit4::class)
class OcrTextLayerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    @Test
    fun keepsLettersOutsideWesternEuropean() {
        val words = listOf(
            "Zażółć", "gęślą", "jaźń", "Příliš", "žluťoučký", "Győr", "București", "țară",
            "Işık", "İstanbul", "šešėlių", "Tiếng", "Việt", "don’t", "“quoted”", "—", "5€"
        )
        assertEquals(words, searchablePages(listOf(words)).single())
    }

    @Test
    fun keepsWordsOnEveryPage() {
        val pages = listOf(listOf("plain", "café"), listOf("łódź", "plain"), listOf("dağ", "źródło"))
        assertEquals(pages, searchablePages(pages))
    }

    @Test
    fun leavesOutOnlyCharactersWithoutGlyph() {
        assertEquals(listOf(listOf("Łatwe", "done")), searchablePages(listOf(listOf("Łatwe✓", "🔒", "🔒done"))))
    }

    @Test
    fun keepsWordsWithTouchingBoxesApart() {
        val words = listOf(
            OcrWord("Mọi", OcrBoundingBox(100, 100, 152, 145), 1f),
            OcrWord("người", OcrBoundingBox(152, 100, 240, 145), 1f)
        )
        assertEquals(listOf(listOf("Mọi người")), readLines(createPdf(listOf(words))))
    }

    @Test
    fun embedsNoFontForWesternEuropeanWords() {
        val plain = createSearchablePdf(listOf(listOf("Hello", "café", "Straße")))
        PDDocument.load(plain).use { document ->
            val resources = document.getPage(0).resources
            assertTrue(resources.fontNames.all { !resources.getFont(it).isEmbedded })
        }
    }

    private fun searchablePages(pages: List<List<String>>): List<List<String>> =
        readLines(createSearchablePdf(pages))

    private fun readLines(pdf: ByteArray): List<List<String>> = PDDocument.load(pdf).use { document ->
        (1..document.numberOfPages).map { page ->
            val stripper = PDFTextStripper()
            stripper.startPage = page
            stripper.endPage = page
            stripper.getText(document).lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    /** One word per line. */
    private fun createSearchablePdf(pages: List<List<String>>): ByteArray = createPdf(
        pages.map { words ->
            words.mapIndexed { index, word ->
                val top = 100 + index * 60
                OcrWord(word, OcrBoundingBox(100, top, 300, top + 30), 1f)
            }
        }
    )

    /** The words as the OCR would report them for pages rendered at 144 dpi. */
    private fun createPdf(pages: List<List<OcrWord>>): ByteArray {
        val processor = PdfOcrProcessor(context)
        val bytes = ByteArrayOutputStream()
        PDDocument().use { document ->
            val fonts = processor.TextLayerFonts(document)
            for (words in pages) {
                val page = PDPage()
                document.addPage(page)
                processor.addTextLayerToPage(document, page, words, fonts, 1224, 1584, 144f)
            }
            document.save(bytes)
        }
        return bytes.toByteArray()
    }
}
