package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Inverts PDF page colors (light <-> dark) for comfortable reading or dark-mode printing.
 */
object PdfColorInverter {

    suspend fun invertPdf(
        context: Context,
        inputUri: Uri,
        outputStream: OutputStream,
        dpi: Int = 150,
        onProgress: (Float) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        var tempPdf: File? = null
        var pfd: ParcelFileDescriptor? = null
        var androidRenderer: PdfRenderer? = null
        var sourceDoc: PDDocument? = null
        var pdfBoxRenderer: PDFRenderer? = null
        val outDoc = PDDocument(MemoryUsageSetting.setupTempFileOnly())

        try {
            val sourceFile = if (inputUri.scheme == "file" && inputUri.path != null) {
                File(inputUri.path!!)
            } else {
                val temp = File.createTempFile("invert_src_", ".pdf", context.cacheDir)
                context.contentResolver.openInputStream(inputUri)?.use { input ->
                    FileOutputStream(temp).use { out -> input.copyTo(out) }
                } ?: return@withContext Result.failure(IllegalStateException("Cannot open input PDF"))
                tempPdf = temp
                temp
            }

            try {
                pfd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                androidRenderer = PdfRenderer(pfd)
            } catch (_: Exception) {
                try { pfd?.close() } catch (_: Exception) {}
                pfd = null
                androidRenderer = null
            }

            val totalPages = if (androidRenderer != null) {
                androidRenderer.pageCount
            } else {
                sourceDoc = PDDocument.load(sourceFile, MemoryUsageSetting.setupTempFileOnly())
                pdfBoxRenderer = PDFRenderer(sourceDoc)
                sourceDoc.numberOfPages
            }

            if (totalPages <= 0) {
                return@withContext Result.failure(IllegalStateException("PDF has no pages"))
            }

            val invertMatrix = ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val invertPaint = Paint().apply {
                colorFilter = ColorMatrixColorFilter(invertMatrix)
            }

            val scale = dpi / 72f

            for (i in 0 until totalPages) {
                yield()
                var pageBitmap: Bitmap? = null
                var invertedBitmap: Bitmap? = null
                try {
                    val pageWidthPt: Float
                    val pageHeightPt: Float
                    if (androidRenderer != null) {
                        val page = androidRenderer.openPage(i)
                        try {
                            pageWidthPt = page.width.toFloat()
                            pageHeightPt = page.height.toFloat()
                            val w = (pageWidthPt * scale).toInt().coerceAtLeast(1)
                            val h = (pageHeightPt * scale).toInt().coerceAtLeast(1)
                            pageBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            pageBitmap.eraseColor(Color.WHITE)
                            page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        } finally {
                            page.close()
                        }
                    } else {
                        val box = sourceDoc!!.getPage(i).mediaBox ?: PDRectangle.A4
                        pageWidthPt = box.width
                        pageHeightPt = box.height
                        pageBitmap = pdfBoxRenderer!!.renderImageWithDPI(i, dpi.toFloat())
                    }

                    invertedBitmap = Bitmap.createBitmap(
                        pageBitmap!!.width,
                        pageBitmap.height,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(invertedBitmap)
                    canvas.drawBitmap(pageBitmap, 0f, 0f, invertPaint)

                    val outPage = PDPage(PDRectangle(pageWidthPt, pageHeightPt))
                    outDoc.addPage(outPage)
                    val pdImage = JPEGFactory.createFromImage(outDoc, invertedBitmap, 0.90f)
                    PDPageContentStream(outDoc, outPage).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, pageWidthPt, pageHeightPt)
                    }
                } finally {
                    if (pageBitmap != null && !pageBitmap.isRecycled) pageBitmap.recycle()
                    if (invertedBitmap != null && !invertedBitmap.isRecycled) invertedBitmap.recycle()
                }
                onProgress((i + 1).toFloat() / totalPages)
            }

            outDoc.save(outputStream)
            outputStream.flush()
            Result.success(totalPages)
        } catch (e: OutOfMemoryError) {
            Result.failure(IllegalStateException("Not enough memory to invert PDF"))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { outDoc.close() } catch (_: Exception) {}
            try { androidRenderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            try { sourceDoc?.close() } catch (_: Exception) {}
            try { tempPdf?.delete() } catch (_: Exception) {}
        }
    }
}
