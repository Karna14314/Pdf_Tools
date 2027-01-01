package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.yourname.pdftoolkit.util.LowMemoryException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Page sizes for PDF creation.
 */
enum class PageSize(val rectangle: PDRectangle) {
    A4(PDRectangle.A4),
    A3(PDRectangle.A3),
    LETTER(PDRectangle.LETTER),
    LEGAL(PDRectangle.LEGAL),
    FIT_IMAGE(PDRectangle.A4) // Will be adjusted to fit image
}

enum class PageOrientation {
    AUTO,
    PORTRAIT,
    LANDSCAPE
}

/**
 * Image formats for PDF to image conversion.
 * WebP is recommended as default for best compression-quality balance.
 */
enum class ImageFormat(val extension: String, val mimeType: String) {
    WEBP("webp", "image/webp"),
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg")
}

/**
 * Handles image to PDF and PDF to image conversion operations.
 */
class ImageConverter {
    
    /**
     * Convert multiple images to a single PDF.
     * 
     * @param context Android context
     * @param imageUris List of image URIs (supports JPEG, PNG)
     * @param outputStream Output stream for the PDF
     * @param pageSize Page size for the PDF
     * @param quality Image quality (1-100, only affects JPEG images)
     * @param onProgress Progress callback (0.0 to 1.0)
     * @return Number of images converted
     */
    suspend fun imagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        outputStream: OutputStream,
        pageSize: PageSize = PageSize.A4,
        quality: Int = 85,
        orientation: PageOrientation = PageOrientation.AUTO,
        onProgress: (Float) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (imageUris.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("No images provided")
            )
        }
        
        var document: PDDocument? = null
        var tempFile: File? = null
        
        try {
            val doc = PDDocument(MemoryUsageSetting.setupTempFileOnly())
            document = doc
            imageUris.forEachIndexed { index, uri ->
                val bitmap = loadBitmap(context, uri)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Cannot load image: $uri")
                    )
                
                try {
                    addImageAsPage(doc, bitmap, pageSize, orientation)
                } finally {
                    bitmap.recycle()
                }
                
                onProgress((index + 1).toFloat() / imageUris.size)
            }
            
            // Stage in a temp file first so OOM never leaves partial output in outputStream.
            val stagedFile = File.createTempFile("img_to_pdf_", ".pdf", context.cacheDir)
            tempFile = stagedFile
            doc.save(stagedFile)
            stagedFile.inputStream().use { stagedIn ->
                stagedIn.copyTo(outputStream)
                outputStream.flush()
            }
            
            Result.success(imageUris.size)
            
        } catch (oom: OutOfMemoryError) {
            System.gc()
            Result.failure(
                LowMemoryException(
                    "Not enough memory to convert images to PDF. Try fewer or smaller images.",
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
     * Convert PDF pages to images.
     * 
     * @param context Android context
     * @param inputUri URI of the PDF
     * @param format Output image format
     * @param dpi Resolution (72, 150, 300, etc.)
     * @param pageNumbers Specific pages to convert (1-indexed), or null for all pages
     * @param outputCallback Callback for each generated image (pageNumber, bitmap)
     * @param onProgress Progress callback (0.0 to 1.0)
     * @return Number of images created
     */
    suspend fun pdfToImages(
        context: Context,
        inputUri: Uri,
        format: ImageFormat = ImageFormat.PNG,
        dpi: Int = 150,
        pageNumbers: List<Int>? = null,
        outputCallback: suspend (pageNumber: Int, bitmap: Bitmap) -> Unit,
        onProgress: (Float) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        var renderer: PDFRenderer? = null
        var androidRenderer: PdfRenderer? = null
        var pfd: ParcelFileDescriptor? = null
        var tempPdfFile: File? = null
        var decryptedTempFile: File? = null
        
        try {
            val sourceFile: File = if (inputUri.scheme == "file" && inputUri.path != null) {
                File(inputUri.path!!)
            } else {
                val temp = File.createTempFile("img_conv_", ".pdf", context.cacheDir)
                context.contentResolver.openInputStream(inputUri)?.use { input ->
                    FileOutputStream(temp).use { output -> input.copyTo(output) }
                } ?: return@withContext Result.failure(
                    IllegalStateException("Cannot open input file")
                )
                tempPdfFile = temp
                temp
            }

            // Try native Android PdfRenderer (PDFium) first so non-embedded CJK/system fonts render accurately.
            try {
                pfd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                androidRenderer = PdfRenderer(pfd)
            } catch (_: Exception) {
                try { pfd?.close() } catch (_: Exception) {}
                pfd = null
                androidRenderer = null
            }

            val totalPages: Int
            if (androidRenderer != null) {
                totalPages = androidRenderer.pageCount
            } else {
                document = PDDocument.load(sourceFile, MemoryUsageSetting.setupTempFileOnly())
                totalPages = document.numberOfPages
                if (totalPages > 0 && document.isEncrypted) {
                    try {
                        val decTemp = File.createTempFile("img_conv_dec_", ".pdf", context.cacheDir)
                        document.isAllSecurityToBeRemoved = true
                        document.save(decTemp)
                        document.isAllSecurityToBeRemoved = false
                        decryptedTempFile = decTemp
                        pfd = ParcelFileDescriptor.open(decTemp, ParcelFileDescriptor.MODE_READ_ONLY)
                        androidRenderer = PdfRenderer(pfd)
                    } catch (_: Exception) {
                        document.isAllSecurityToBeRemoved = false
                        try { pfd?.close() } catch (_: Exception) {}
                        pfd = null
                        androidRenderer = null
                    }
                }
                if (androidRenderer == null && totalPages > 0) {
                    renderer = PDFRenderer(document)
                }
            }
            
            if (totalPages == 0) {
                return@withContext Result.failure(
                    IllegalStateException("PDF has no pages")
                )
            }
            
            val pagesToConvert = pageNumbers ?: (1..totalPages).toList()
            
            // Validate page numbers
            val invalidPages = pagesToConvert.filter { it < 1 || it > totalPages }
            if (invalidPages.isNotEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Invalid page numbers: $invalidPages")
                )
            }
            
            // Process pages ONE AT A TIME to prevent OOM
            pagesToConvert.forEachIndexed { index, pageNum ->
                try {
                    val sourceBitmap: Bitmap = if (androidRenderer != null) {
                        val page = androidRenderer.openPage(pageNum - 1)
                        try {
                            val scale = dpi / 72f
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bm.eraseColor(Color.WHITE)
                            page.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bm
                        } finally {
                            page.close()
                        }
                    } else {
                        val pdfRenderer = renderer ?: throw IllegalStateException("PDFRenderer is null")
                        pdfRenderer.renderImageWithDPI(pageNum - 1, dpi.toFloat())
                    }
                    
                    // Convert to RGB_565 to halve memory usage
                    val bitmap = if (sourceBitmap.config != Bitmap.Config.RGB_565) {
                        val converted = sourceBitmap.copy(Bitmap.Config.RGB_565, false)
                        sourceBitmap.recycle()
                        converted
                    } else {
                        sourceBitmap
                    }
                    
                    // Guard: Ensure bitmap is valid before callback
                    if (bitmap == null || bitmap.isRecycled) {
                        throw IllegalStateException("Failed to render page $pageNum")
                    }
                    
                    try {
                        outputCallback(pageNum, bitmap)
                    } finally {
                        // Recycle immediately after use
                        if (!bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                    
                    onProgress((index + 1).toFloat() / pagesToConvert.size)
                    
                    // Yield to allow cancellation and GC between pages
                    yield()
                    System.gc()
                    
                } catch (e: OutOfMemoryError) {
                    System.gc()
                    throw IllegalStateException("Not enough memory to convert page $pageNum. Try with a smaller PDF or lower DPI.")
                }
            }
            
            Result.success(pagesToConvert.size)
            
        } catch (e: OutOfMemoryError) {
            Result.failure(
                IllegalStateException("Not enough memory. Try with a smaller PDF or lower DPI.")
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            renderer = null
            try { androidRenderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            document?.close()
            try { tempPdfFile?.delete() } catch (_: Exception) {}
            try { decryptedTempFile?.delete() } catch (_: Exception) {}
        }
    }
    
    /**
     * Load a bitmap from a URI with memory-efficient options.
     */
    private fun loadBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                // First, get image dimensions
                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeStream(inputStream, null, options)
                
                // Calculate sample size to avoid OOM
                val maxDimension = 2048
                var sampleSize = 1
                while (options.outWidth / sampleSize > maxDimension || 
                       options.outHeight / sampleSize > maxDimension) {
                    sampleSize *= 2
                }
                
                // Decode with sample size
                context.contentResolver.openInputStream(uri)?.use { stream2 ->
                    val decodeOptions = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    BitmapFactory.decodeStream(stream2, null, decodeOptions)
                }
            }
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Add an image as a new page in the document.
     * Uses JPEGFactory for large images to reduce memory usage.
     */
    private fun addImageAsPage(
        document: PDDocument,
        bitmap: Bitmap,
        pageSize: PageSize,
        orientation: PageOrientation = PageOrientation.AUTO
    ) {
        val baseRect = if (pageSize == PageSize.FIT_IMAGE) {
            PDRectangle(bitmap.width.toFloat(), bitmap.height.toFloat())
        } else {
            val rect = pageSize.rectangle
            val wantLandscape = when (orientation) {
                PageOrientation.LANDSCAPE -> true
                PageOrientation.PORTRAIT -> false
                PageOrientation.AUTO -> bitmap.width > bitmap.height
            }
            if (wantLandscape && rect.height > rect.width) {
                PDRectangle(rect.height, rect.width)
            } else if (!wantLandscape && rect.width > rect.height) {
                PDRectangle(rect.height, rect.width)
            } else {
                rect
            }
        }
        val pageRect = baseRect
        
        val page = PDPage(pageRect)
        document.addPage(page)

        // Composite transparent images onto a white background so alpha doesn't turn black.
        val opaqueBitmap = if (bitmap.hasAlpha()) {
            val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(flattened)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bitmap, 0f, 0f, null)
            flattened
        } else {
            bitmap
        }

        try {
            // Use JPEGFactory for large images to save memory, LosslessFactory for small ones
            val pixelCount = opaqueBitmap.width * opaqueBitmap.height
            val pdImage = if (pixelCount > 1024 * 1024) { // > 1MP use JPEG
                JPEGFactory.createFromImage(document, opaqueBitmap, 0.9f)
            } else {
                LosslessFactory.createFromImage(document, opaqueBitmap)
            }

            // Calculate scaling to fit the page while maintaining aspect ratio
            val pageWidth = pageRect.width
            val pageHeight = pageRect.height
            val imageWidth = opaqueBitmap.width.toFloat()
            val imageHeight = opaqueBitmap.height.toFloat()

            val scale = minOf(pageWidth / imageWidth, pageHeight / imageHeight)
            val scaledWidth = imageWidth * scale
            val scaledHeight = imageHeight * scale

            // Center the image on the page
            val x = (pageWidth - scaledWidth) / 2
            val y = (pageHeight - scaledHeight) / 2

            PDPageContentStream(document, page).use { contentStream ->
                contentStream.drawImage(pdImage, x, y, scaledWidth, scaledHeight)
            }
        } finally {
            if (opaqueBitmap !== bitmap && !opaqueBitmap.isRecycled) {
                opaqueBitmap.recycle()
            }
        }
    }
}
