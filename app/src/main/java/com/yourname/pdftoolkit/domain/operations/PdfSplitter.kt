package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import com.yourname.pdftoolkit.util.LowMemoryException
import com.yourname.pdftoolkit.util.MemoryGuard

/**
 * Defines different split modes for PDF splitting.
 */
sealed class SplitMode {
    /** Split into individual pages - one file per page */
    object AllPages : SplitMode()
    
    /** Split by specific page ranges */
    data class ByRanges(val ranges: List<PageRange>) : SplitMode()
    
    /** Split every N pages */
    data class EveryNPages(val n: Int) : SplitMode()
    
    /** Extract specific pages */
    data class SpecificPages(val pages: List<Int>) : SplitMode()
}

/**
 * Represents a range of pages (1-indexed, inclusive).
 */
data class PageRange(val start: Int, val end: Int) {
    init {
        require(start >= 1) { "Start page must be >= 1" }
        require(end >= start) { "End page must be >= start page" }
    }
}

/**
 * Result of a split operation.
 */
data class SplitResult(
    val totalFilesCreated: Int,
    val totalPagesProcessed: Int
)

/**
 * Handles PDF split operations.
 * Splits a PDF into multiple documents based on various criteria.
 */
class PdfSplitter {
    
    /**
     * Split a PDF into individual pages.
     * 
     * @param context Android context
     * @param inputUri URI of the PDF to split
     * @param outputCallback Callback for each split document (pageNumber, inputStream -> Unit)
     * @param onProgress Progress callback (0.0 to 1.0)
     * @return Result with split statistics
     */
    suspend fun splitAllPages(
        context: Context,
        inputUri: Uri,
        outputCallback: suspend (pageNumber: Int, inputStream: java.io.InputStream) -> Unit,
        onProgress: (Float) -> Unit = {}
    ): Result<SplitResult> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        
        try {
            MemoryGuard.checkMemory("splitAllPages")
            val inputStream = context.contentResolver.openInputStream(inputUri)
                ?: return@withContext Result.failure(
                    IllegalStateException("Cannot open input file")
                )

            inputStream.use {
                document = PDDocument.load(it, MemoryUsageSetting.setupTempFileOnly())
            }
            val loadedDocument = document ?: return@withContext Result.failure(
                IllegalStateException("Failed to load input PDF")
            )
            val totalPages = loadedDocument.numberOfPages
            
            if (totalPages == 0) {
                return@withContext Result.failure(
                    IllegalStateException("PDF has no pages")
                )
            }
            
            for (pageIndex in 0 until totalPages) {
                val tempFile = File.createTempFile("split_page_", ".pdf", context.cacheDir)
                try {
                    // Create new document backed by temp file to avoid heap OOM
                    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { newDoc ->
                        val page = loadedDocument.getPage(pageIndex)
                        newDoc.importPage(page)
                        newDoc.save(tempFile)
                    }

                    tempFile.inputStream().use { pageStream ->
                        outputCallback(pageIndex + 1, pageStream)
                    }
                } finally {
                    try { tempFile.delete() } catch (_: Exception) {}
                }
                
                onProgress((pageIndex + 1).toFloat() / totalPages)
            }
            
            Result.success(SplitResult(totalPages, totalPages))
            
        } catch (oom: OutOfMemoryError) {
            System.gc()
            Result.failure(
                LowMemoryException(
                    "Not enough memory to split PDF. Try fewer pages or close other apps.",
                    oom
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { document?.close() } catch (_: Exception) {}
        }
    }
    
    /**
     * Split PDF by page ranges.
     */
    suspend fun splitByRanges(
        context: Context,
        inputUri: Uri,
        ranges: List<PageRange>,
        outputCallback: suspend (rangeIndex: Int, inputStream: java.io.InputStream) -> Unit,
        onProgress: (Float) -> Unit = {}
    ): Result<SplitResult> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        
        try {
            MemoryGuard.checkMemory("splitByRanges")
            val inputStream = context.contentResolver.openInputStream(inputUri)
                ?: return@withContext Result.failure(
                    IllegalStateException("Cannot open input file")
                )

            inputStream.use {
                document = PDDocument.load(it, MemoryUsageSetting.setupTempFileOnly())
            }
            val loadedDocument = document ?: return@withContext Result.failure(
                IllegalStateException("Failed to load input PDF")
            )
            val totalPages = loadedDocument.numberOfPages
            var totalPagesProcessed = 0
            
            ranges.forEachIndexed { rangeIndex, range ->
                // Validate range
                if (range.start > totalPages || range.end > totalPages) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Page range ${range.start}-${range.end} exceeds document pages ($totalPages)")
                    )
                }
                
                val tempFile = File.createTempFile("split_range_", ".pdf", context.cacheDir)
                try {
                    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { newDoc ->
                        for (pageNum in range.start..range.end) {
                            val page = loadedDocument.getPage(pageNum - 1) // 0-indexed
                            newDoc.importPage(page)
                            totalPagesProcessed++
                        }
                        newDoc.save(tempFile)
                    }

                    tempFile.inputStream().use { rangeStream ->
                        outputCallback(rangeIndex + 1, rangeStream)
                    }
                } finally {
                    try { tempFile.delete() } catch (_: Exception) {}
                }
                
                onProgress((rangeIndex + 1).toFloat() / ranges.size)
            }
            
            Result.success(SplitResult(ranges.size, totalPagesProcessed))
            
        } catch (oom: OutOfMemoryError) {
            System.gc()
            Result.failure(
                LowMemoryException(
                    "Not enough memory to split PDF. Try smaller page ranges or close other apps.",
                    oom
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { document?.close() } catch (_: Exception) {}
        }
    }
    
    /**
     * Extract specific pages from a PDF into a new document.
     */
    suspend fun extractPages(
        context: Context,
        inputUri: Uri,
        pageNumbers: List<Int>, // 1-indexed
        outputStream: OutputStream,
        onProgress: (Float) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        var tempFile: File? = null
        
        try {
            MemoryGuard.checkMemory("extractPages")
            val inputStream = context.contentResolver.openInputStream(inputUri)
                ?: return@withContext Result.failure(
                    IllegalStateException("Cannot open input file")
                )

            inputStream.use {
                document = PDDocument.load(it, MemoryUsageSetting.setupTempFileOnly())
            }
            val loadedDocument = document ?: return@withContext Result.failure(
                IllegalStateException("Failed to load input PDF")
            )
            val totalPages = loadedDocument.numberOfPages
            
            // Validate page numbers
            val invalidPages = pageNumbers.filter { it < 1 || it > totalPages }
            if (invalidPages.isNotEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Invalid page numbers: $invalidPages (document has $totalPages pages)")
                )
            }
            
            // Stage in a temp file first so OOM never leaves partial output in outputStream.
            val stagedFile = File.createTempFile("split_extract_", ".pdf", context.cacheDir)
            tempFile = stagedFile
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { newDoc ->
                pageNumbers.forEachIndexed { index, pageNum ->
                    val page = loadedDocument.getPage(pageNum - 1) // 0-indexed
                    newDoc.importPage(page)
                    onProgress((index + 1).toFloat() / pageNumbers.size)
                }
                
                newDoc.save(stagedFile)
            }
            stagedFile.inputStream().use { stagedIn ->
                stagedIn.copyTo(outputStream)
                outputStream.flush()
            }
            
            Result.success(pageNumbers.size)
            
        } catch (oom: OutOfMemoryError) {
            System.gc()
            Result.failure(
                LowMemoryException(
                    "Not enough memory to extract pages. Try fewer pages or close other apps.",
                    oom
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { document?.close() } catch (_: Exception) {}
            try { tempFile?.delete() } catch (_: Exception) {}
        }
    }
    
    /**
     * Get the page count of a PDF.
     */
    suspend fun getPageCount(
        context: Context,
        uri: Uri
    ): Int = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        try {
            MemoryGuard.checkMemory("getPageCount")
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                document = PDDocument.load(inputStream, MemoryUsageSetting.setupTempFileOnly())
                document?.numberOfPages ?: 0
            } ?: 0
        } catch (e: LowMemoryException) {
            throw e
        } catch (e: Exception) {
            0
        } finally {
            document?.close()
        }
    }
    
    /**
     * Extension to save PDDocument to an OutputStream.
     */
    private suspend fun PDDocument.saveToOutputStream(): java.io.ByteArrayInputStream {
        val byteArrayOutputStream = java.io.ByteArrayOutputStream()
        save(byteArrayOutputStream)
        val bytes = byteArrayOutputStream.toByteArray()
        return java.io.ByteArrayInputStream(bytes)
    }
}
