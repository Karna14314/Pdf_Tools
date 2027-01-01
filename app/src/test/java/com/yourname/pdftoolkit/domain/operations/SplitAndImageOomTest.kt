package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SplitAndImageOomTest {

    private lateinit var context: Context
    private lateinit var workDir: File
    private lateinit var samplePdf: File
    private lateinit var sampleImage: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        PDFBoxResourceLoader.init(context)
        context.cacheDir.mkdirs()
        workDir = File(context.cacheDir, "oom_test_${System.nanoTime()}").apply { mkdirs() }
        samplePdf = File(workDir, "sample.pdf").also { createPdf(it, 3) }
        sampleImage = File(workDir, "sample.png").also { createImage(it) }
    }

    @After
    fun tearDown() {
        workDir.deleteRecursively()
    }

    @Test
    fun `splitAllPages returns Result failure on OutOfMemoryError and leaves no temp files`() = runBlocking {
        val beforeTemp = tempFilesSnapshot()
        val splitter = PdfSplitter()
        val result = splitter.splitAllPages(
            context = context,
            inputUri = Uri.fromFile(samplePdf),
            outputCallback = { _, _ -> throw OutOfMemoryError("simulated split OOM") }
        )
        assertTrue("Expected Result.failure on OOM", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected clear memory message, got: $message", message.contains("Not enough memory", ignoreCase = true))
        assertEquals("Leftover temp files found", beforeTemp, tempFilesSnapshot())
    }

    @Test
    fun `splitByRanges returns Result failure on OutOfMemoryError and leaves no temp files`() = runBlocking {
        val beforeTemp = tempFilesSnapshot()
        val splitter = PdfSplitter()
        val result = splitter.splitByRanges(
            context = context,
            inputUri = Uri.fromFile(samplePdf),
            ranges = listOf(PageRange(1, 2)),
            outputCallback = { _, _ -> throw OutOfMemoryError("simulated range split OOM") }
        )
        assertTrue("Expected Result.failure on OOM", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected clear memory message, got: $message", message.contains("Not enough memory", ignoreCase = true))
        assertEquals("Leftover temp files found", beforeTemp, tempFilesSnapshot())
    }

    @Test
    fun `extractPages returns Result failure on OutOfMemoryError with no partial output`() = runBlocking {
        val beforeTemp = tempFilesSnapshot()
        val splitter = PdfSplitter()
        val output = ByteArrayOutputStream()
        val result = splitter.extractPages(
            context = context,
            inputUri = Uri.fromFile(samplePdf),
            pageNumbers = listOf(1, 2),
            outputStream = output,
            onProgress = { throw OutOfMemoryError("simulated extract OOM") }
        )
        assertTrue("Expected Result.failure on OOM", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected clear memory message, got: $message", message.contains("Not enough memory", ignoreCase = true))
        assertEquals("Must not leave partial output bytes", 0, output.size())
        assertEquals("Leftover temp files found", beforeTemp, tempFilesSnapshot())
    }

    @Test
    fun `imagesToPdf returns Result failure on OutOfMemoryError with no partial output`() = runBlocking {
        val beforeTemp = tempFilesSnapshot()
        val converter = ImageConverter()
        val output = ByteArrayOutputStream()
        val result = converter.imagesToPdf(
            context = context,
            imageUris = listOf(Uri.fromFile(sampleImage)),
            outputStream = output,
            onProgress = { throw OutOfMemoryError("simulated imagesToPdf OOM") }
        )
        assertTrue("Expected Result.failure on OOM", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected clear memory message, got: $message", message.contains("Not enough memory", ignoreCase = true))
        assertEquals("Must not leave partial output bytes", 0, output.size())
        assertEquals("Leftover temp files found", beforeTemp, tempFilesSnapshot())
    }

    @Test
    fun `splitAllPages splitByRanges extractPages and imagesToPdf succeed on valid inputs`() = runBlocking {
        val splitter = PdfSplitter()
        val allPagesSizes = mutableListOf<Int>()
        val splitAllResult = splitter.splitAllPages(
            context = context,
            inputUri = Uri.fromFile(samplePdf),
            outputCallback = { _, stream -> allPagesSizes.add(stream.readBytes().size) }
        )
        assertTrue(splitAllResult.isSuccess)
        assertEquals(3, allPagesSizes.size)
        assertTrue(allPagesSizes.all { it > 0 })

        val rangeSizes = mutableListOf<Int>()
        val splitRangesResult = splitter.splitByRanges(
            context = context,
            inputUri = Uri.fromFile(samplePdf),
            ranges = listOf(PageRange(1, 2), PageRange(3, 3)),
            outputCallback = { _, stream -> rangeSizes.add(stream.readBytes().size) }
        )
        assertTrue(splitRangesResult.isSuccess)
        assertEquals(2, rangeSizes.size)
        assertTrue(rangeSizes.all { it > 0 })

        val extractOut = ByteArrayOutputStream()
        val extractResult = splitter.extractPages(context, Uri.fromFile(samplePdf), listOf(1, 3), extractOut)
        assertTrue(extractResult.isSuccess)
        PDDocument.load(extractOut.toByteArray()).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }

        val imgOut = ByteArrayOutputStream()
        val imgResult = ImageConverter().imagesToPdf(context, listOf(Uri.fromFile(sampleImage)), imgOut)
        assertTrue(imgResult.isSuccess)
        PDDocument.load(imgOut.toByteArray()).use { doc ->
            assertEquals(1, doc.numberOfPages)
        }
    }

    private fun tempFilesSnapshot(): Set<String> =
        context.cacheDir.listFiles()
            ?.filter { it.isFile && (it.name.startsWith("split_") || it.name.startsWith("img_to_pdf_")) }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()

    private fun createPdf(file: File, pages: Int) {
        PDDocument().use { doc ->
            repeat(pages) { doc.addPage(PDPage()) }
            doc.save(file)
        }
    }

    private fun createImage(file: File) {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.RED)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
    }
}
