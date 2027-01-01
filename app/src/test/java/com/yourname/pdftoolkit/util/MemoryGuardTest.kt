package com.yourname.pdftoolkit.util

import android.content.Context
import android.net.Uri
import com.yourname.pdftoolkit.domain.operations.EditableMetadata
import com.yourname.pdftoolkit.domain.operations.MergeItem
import com.yourname.pdftoolkit.domain.operations.MergeItemType
import com.yourname.pdftoolkit.domain.operations.PageRange
import com.yourname.pdftoolkit.domain.operations.PdfMerger
import com.yourname.pdftoolkit.domain.operations.PdfMetadataManager
import com.yourname.pdftoolkit.domain.operations.PdfSecurityManager
import com.yourname.pdftoolkit.domain.operations.PdfSecurityOptions
import com.yourname.pdftoolkit.domain.operations.PdfSplitter
import com.yourname.pdftoolkit.domain.operations.TextExtractor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemoryGuardTest {

    private lateinit var context: Context
    private val dummyUri = Uri.fromFile(File("/nonexistent.pdf"))

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        MemoryGuard.freeMemoryMbProvider = { 10L }
    }

    @After
    fun tearDown() {
        MemoryGuard.freeMemoryMbProvider = {
            val rt = Runtime.getRuntime()
            (rt.maxMemory() - rt.totalMemory() + rt.freeMemory()) / (1024 * 1024)
        }
    }

    @Test
    fun `checkMemory throws LowMemoryException when free memory is below threshold`() {
        try {
            MemoryGuard.checkMemory("unitTest")
            fail("Expected LowMemoryException")
        } catch (e: LowMemoryException) {
            assertTrue(e.message!!.contains("Not enough memory", ignoreCase = true))
        }
    }

    @Test
    fun `ExceptionHandler maps LowMemoryException before generic IOException`() {
        val ex = LowMemoryException("custom detail")
        val message = ExceptionHandler.getErrorMessage(ex)
        assertTrue("Expected not-enough-memory message, got: $message", message.contains("Not enough memory", ignoreCase = true))
        assertFalse("Must not fall through to generic IOException branch: $message", message.startsWith("I/O error:"))
        assertFalse(ExceptionHandler.isRecoverable(ex))
        assertEquals("Try with a smaller PDF or close other apps.", ExceptionHandler.getSuggestedAction(ex))
    }

    @Test
    fun `PdfSplitter returns Result failure on LowMemoryException and propagates from getPageCount`() = runBlocking {
        val splitter = PdfSplitter()
        val splitAll = splitter.splitAllPages(context, dummyUri, { _, _ -> })
        assertTrue(splitAll.exceptionOrNull() is LowMemoryException)

        val splitRanges = splitter.splitByRanges(context, dummyUri, listOf(PageRange(1, 1)), { _, _ -> })
        assertTrue(splitRanges.exceptionOrNull() is LowMemoryException)

        val extracted = splitter.extractPages(context, dummyUri, listOf(1), ByteArrayOutputStream())
        assertTrue(extracted.exceptionOrNull() is LowMemoryException)

        try {
            splitter.getPageCount(context, dummyUri)
            fail("getPageCount must throw LowMemoryException instead of returning 0")
        } catch (_: LowMemoryException) {
            // expected
        }
    }

    @Test
    fun `PdfMerger returns Result failure on LowMemoryException and propagates from getTotalPageCount`() = runBlocking {
        val merger = PdfMerger()
        val item = MergeItem(uri = dummyUri, name = "a.pdf", size = 0L, formattedSize = "0 B", type = MergeItemType.PDF)
        val merged = merger.mergeItems(context, listOf(item), ByteArrayOutputStream())
        assertTrue(merged.exceptionOrNull() is LowMemoryException)

        try {
            merger.getTotalPageCount(context, listOf(dummyUri))
            fail("getTotalPageCount must throw LowMemoryException instead of returning 0")
        } catch (_: LowMemoryException) {
            // expected
        }
    }

    @Test
    fun `PdfMetadataManager returns Result failure on LowMemoryException`() = runBlocking {
        val manager = PdfMetadataManager()
        assertTrue(manager.readMetadata(context, dummyUri).exceptionOrNull() is LowMemoryException)
        assertTrue(manager.updateMetadata(context, dummyUri, ByteArrayOutputStream(), EditableMetadata()).exceptionOrNull() is LowMemoryException)
        assertTrue(manager.removeMetadata(context, dummyUri, ByteArrayOutputStream()).exceptionOrNull() is LowMemoryException)
    }

    @Test
    fun `TextExtractor returns Result failure or propagates LowMemoryException without silent empty values`() = runBlocking {
        val extractor = TextExtractor()
        assertTrue(extractor.extractToTextFile(context, dummyUri, ByteArrayOutputStream()).exceptionOrNull() is LowMemoryException)

        listOf(
            "extractToString" to suspend { extractor.extractToString(context, dummyUri) },
            "extractFromPage" to suspend { extractor.extractFromPage(context, dummyUri, 1) },
            "hasExtractableText" to suspend { extractor.hasExtractableText(context, dummyUri) },
            "getWordCount" to suspend { extractor.getWordCount(context, dummyUri) },
            "searchText" to suspend { extractor.searchText(context, dummyUri, "hello") }
        ).forEach { (name, block) ->
            try {
                block()
                fail("$name must throw LowMemoryException instead of silently returning empty/0/false")
            } catch (_: LowMemoryException) {
                // expected
            }
        }
    }

    @Test
    fun `PdfSecurityManager returns Result failure on LowMemoryException`() = runBlocking {
        val manager = PdfSecurityManager()
        val opts = PdfSecurityOptions(password = "secret")
        assertTrue(manager.encryptPdf(context, dummyUri, ByteArrayOutputStream(), opts).exceptionOrNull() is LowMemoryException)
        assertTrue(manager.decryptPdf(context, dummyUri, ByteArrayOutputStream(), "secret").exceptionOrNull() is LowMemoryException)
    }
}
