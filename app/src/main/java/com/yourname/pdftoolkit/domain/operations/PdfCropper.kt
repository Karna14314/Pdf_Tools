package com.yourname.pdftoolkit.domain.operations

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

data class CropPdfResult(
    val success: Boolean,
    val pagesCropped: Int = 0,
    val errorMessage: String? = null
)

/**
 * Crops PDF page bounds using percentage margins (left/top/right/bottom in 0f..0.45f).
 */
class PdfCropper {

    suspend fun cropPdf(
        context: Context,
        inputUri: Uri,
        outputStream: OutputStream,
        leftPct: Float,
        topPct: Float,
        rightPct: Float,
        bottomPct: Float,
        targetPages: Set<Int>? = null, // null = all pages (1-indexed)
        onProgress: (Float) -> Unit = {}
    ): CropPdfResult = withContext(Dispatchers.IO) {
        var document: PDDocument? = null
        try {
            val l = leftPct.coerceIn(0f, 0.45f)
            val t = topPct.coerceIn(0f, 0.45f)
            val r = rightPct.coerceIn(0f, 0.45f)
            val b = bottomPct.coerceIn(0f, 0.45f)
            if (l + r >= 0.9f || t + b >= 0.9f) {
                return@withContext CropPdfResult(false, errorMessage = "Crop margins leave too little page area")
            }

            onProgress(0.1f)
            val inputStream = context.contentResolver.openInputStream(inputUri)
                ?: return@withContext CropPdfResult(false, errorMessage = "Cannot open input PDF")
            document = PDDocument.load(inputStream, MemoryUsageSetting.setupTempFileOnly())
            val total = document.numberOfPages
            if (total == 0) {
                return@withContext CropPdfResult(false, errorMessage = "PDF has no pages")
            }

            var croppedCount = 0
            for (i in 0 until total) {
                val pageNum = i + 1
                if (targetPages == null || pageNum in targetPages) {
                    val page = document.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    val newX = box.lowerLeftX + box.width * l
                    val newY = box.lowerLeftY + box.height * b
                    val newW = (box.width * (1f - l - r)).coerceAtLeast(10f)
                    val newH = (box.height * (1f - t - b)).coerceAtLeast(10f)
                    page.cropBox = PDRectangle(newX, newY, newW, newH)
                    croppedCount++
                }
                onProgress(0.15f + 0.7f * (i + 1).toFloat() / total.toFloat())
            }

            document.save(outputStream)
            outputStream.flush()
            onProgress(1.0f)
            CropPdfResult(success = true, pagesCropped = croppedCount)
        } catch (e: Exception) {
            CropPdfResult(false, errorMessage = e.message ?: "Failed to crop PDF")
        } finally {
            try { document?.close() } catch (_: Exception) {}
        }
    }
}
