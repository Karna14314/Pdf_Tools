package com.yourname.pdftoolkit.util

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.FileOutputStream

/**
 * Print utility for PDF documents.
 *
 * Provides a simple way to print PDFs using Android's PrintManager.
 * Works with any PDF URI (content://, file://, etc.).
 */
object PrintUtils {

    /**
     * Print a PDF document using the system print dialog.
     *
     * @param context Application context
     * @param uri PDF document URI to print
     * @param documentName Optional document name shown in print dialog (defaults to "PDF Document")
     * @return true if print job was started successfully, false otherwise
     */
    fun printPdf(context: Context, uri: Uri, documentName: String = "PDF Document"): Boolean {
        return try {
            if (uri.scheme == "content") {
                val client = context.contentResolver.acquireContentProviderClient(uri)
                if (client == null) {
                    return false
                } else {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        client.close()
                    } else {
                        @Suppress("DEPRECATION")
                        client.release()
                    }
                }
            } else if (uri == Uri.EMPTY) {
                return false
            }

            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: return false

            // Fail fast on unreadable URIs; close the probe fd immediately to avoid leaks.
            context.contentResolver.openFileDescriptor(uri, "r")?.use { } ?: return false

            val printAdapter = object : PrintDocumentAdapter() {
                private var totalPageCount: Int = PrintDocumentInfo.PAGE_COUNT_UNKNOWN

                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    try {
                        if (cancellationSignal?.isCanceled == true) {
                            callback.onLayoutCancelled()
                            return
                        }

                        totalPageCount = try {
                            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                                PdfRenderer(pfd).use { it.pageCount }
                            } ?: PrintDocumentInfo.PAGE_COUNT_UNKNOWN
                        } catch (_: Exception) {
                            PrintDocumentInfo.PAGE_COUNT_UNKNOWN
                        }

                        val info = PrintDocumentInfo.Builder(documentName)
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .apply {
                                if (totalPageCount > 0) setPageCount(totalPageCount)
                            }
                            .build()

                        callback.onLayoutFinished(info, true)
                    } catch (e: Exception) {
                        try {
                            callback.onLayoutFailed(e.message ?: "Print layout failed")
                        } catch (_: Exception) {
                        }
                    }
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                        return
                    }

                    try {
                        val wantsAllPages = pages.isNullOrEmpty() ||
                            pages.any { it == PageRange.ALL_PAGES } ||
                            (totalPageCount > 0 && pages.size == 1 && pages[0].start == 0 && pages[0].end >= totalPageCount - 1)

                        if (wantsAllPages) {
                            val input = context.contentResolver.openInputStream(uri)
                                ?: run {
                                    callback.onWriteFailed("Cannot open document for printing")
                                    return
                                }
                            input.use {
                                // Flush only: destination fd is owned by the print framework.
                                val output = FileOutputStream(destination.fileDescriptor)
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    if (cancellationSignal?.isCanceled == true) {
                                        callback.onWriteCancelled()
                                        return
                                    }
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                }
                                output.flush()
                            }
                            if (cancellationSignal?.isCanceled == true) {
                                callback.onWriteCancelled()
                                return
                            }
                            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        } else {
                            val input = context.contentResolver.openInputStream(uri)
                                ?: run {
                                    callback.onWriteFailed("Cannot open document for printing")
                                    return
                                }
                            val writtenRanges = mutableListOf<PageRange>()
                            input.use { stream ->
                                PDDocument.load(stream, MemoryUsageSetting.setupTempFileOnly()).use { srcDoc ->
                                    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { outDoc ->
                                        val selectedIndices = sortedSetOf<Int>()
                                        pages?.forEach { range ->
                                            val start = range.start.coerceAtLeast(0)
                                            val end = range.end.coerceAtMost(srcDoc.numberOfPages - 1)
                                            if (start <= end) {
                                                for (idx in start..end) selectedIndices.add(idx)
                                                writtenRanges.add(PageRange(start, end))
                                            }
                                        }
                                        selectedIndices.forEach { idx ->
                                            outDoc.importPage(srcDoc.getPage(idx))
                                        }
                                        val output = FileOutputStream(destination.fileDescriptor)
                                        outDoc.save(output)
                                        output.flush()
                                    }
                                }
                            }
                            if (cancellationSignal?.isCanceled == true) {
                                callback.onWriteCancelled()
                                return
                            }
                            callback.onWriteFinished(
                                if (writtenRanges.isNotEmpty()) writtenRanges.toTypedArray() else arrayOf(PageRange.ALL_PAGES)
                            )
                        }
                    } catch (e: Exception) {
                        try {
                            callback.onWriteFailed(e.message ?: "Print failed")
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            printManager.print(documentName, printAdapter, PrintAttributes.Builder().build())
            true
        } catch (e: Exception) {
            // Print failed silently — do not crash
            false
        }
    }
}
