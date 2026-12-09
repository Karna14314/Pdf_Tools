package com.yourname.pdftoolkit.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Bottom navigation tabs - 2 tabs only (Settings is in top bar).
 */
enum class BottomNavTab(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    TOOLS("tools", "Tools", Icons.Default.Build),
    FILES("files", "Files", Icons.Default.Folder)
}

/**
 * Sealed class representing all navigation destinations in the app.
 * Each screen has a unique route string for navigation.
 */
sealed class Screen(val route: String) {
    // Main tabs
    object Tools : Screen("tools")
    object Files : Screen("files")
    object Settings : Screen("settings")
    
    // PDF Viewer (native/AndroidX viewer - primary route)
    object PdfViewer : Screen("pdf_viewer?uri={uri}&name={name}") {
        fun createRoute(uri: String, name: String): String {
            return "pdf_viewer?uri=$uri&name=$name"
        }
    }

    // PDF Viewer Legacy (full-featured viewer with annotations)
    // unused - routes merged into PdfViewer
    object PdfViewerLegacy : Screen("pdf_viewer_legacy?uri={uri}&name={name}") {
        fun createRoute(uri: String, name: String = "PDF Document"): String {
            return "pdf_viewer_legacy?uri=$uri&name=$name"
        }
    }
    
    // PDF Tools
    object Merge : Screen("merge")
    object Split : Screen("split")
    object Compress : Screen("compress")
    object Convert : Screen("convert")
    object PdfToImage : Screen("pdf_to_image")
    object Extract : Screen("extract")
    object Rotate : Screen("rotate")
    object Security : Screen("security")
    object Metadata : Screen("metadata")
    object PageNumber : Screen("page_number")
    object Organize : Screen("organize")
    object Reorder : Screen("reorder")
    object Unlock : Screen("unlock")
    object Repair : Screen("repair")
    object HtmlToPdf : Screen("html_to_pdf")
    object ExtractText : Screen("extract_text")
    object Watermark : Screen("watermark")
    object Flatten : Screen("flatten")
    object InvertPdf : Screen("invert_pdf")
    object CropPdf : Screen("crop_pdf")
    object SignPdf : Screen("sign_pdf")
    object FillForms : Screen("fill_forms")
    object Annotate : Screen("annotate")
    object ScanToPdf : Screen("scan_to_pdf")
    object DocToPdf : Screen("doc_to_pdf")
    object DocViewer : Screen("doc_viewer?uri={uri}&name={name}") {
        fun createRoute(uri: String, name: String): String {
            return "doc_viewer?uri=$uri&name=$name"
        }
    }
    object Ocr : Screen("ocr")
    object PrintStudio : Screen("print_studio")
    object ImageTools : Screen("image_tools?operation={operation}") {
        fun createRoute(operation: String = "resize"): String {
            return "image_tools?operation=$operation"
        }
    }
    
    // Legacy compatibility
    object Home : Screen("tools")
    
    companion object {
        /**
         * Returns the Screen object for a given tool ID.
         * Used to navigate from ToolsScreen tool cards.
         */
        fun fromToolId(toolId: String): Screen {
            return when (toolId) {
                "merge" -> Merge
                "split" -> Split
                "compress" -> Compress
                "image_to_pdf" -> Convert
                "pdf_to_image" -> PdfToImage
                "reorder" -> Reorder
                "delete_pages" -> Organize
                "rotate" -> Rotate
                "extract" -> Extract
                "html_to_pdf" -> HtmlToPdf
                "scan_to_pdf" -> ScanToPdf
                "doc_to_pdf" -> DocToPdf
                "ocr" -> Ocr
                "extract_text" -> ExtractText
                "lock" -> Security
                "unlock" -> Unlock
                "watermark" -> Watermark
                "sign" -> SignPdf
                "image_compress" -> ImageTools
                "image_resize" -> ImageTools
                "image_convert" -> ImageTools
                "image_metadata" -> ImageTools
                "page_numbers" -> PageNumber
                "metadata" -> Metadata
                "flatten" -> Flatten
                "invert_pdf" -> InvertPdf
                "crop_pdf" -> CropPdf
                "annotate" -> Annotate
                "fill_forms" -> FillForms
                "repair" -> Repair
                "print_studio" -> PrintStudio
                "print_imposition" -> PrintStudio
                else -> Tools
            }
        }
        
        /**
         * Returns the route string for a given tool ID.
         * Used for navigation with parameters (e.g., image tools with operation).
         */
        fun getRouteForToolId(toolId: String): String {
            return when (toolId) {
                "image_compress" -> ImageTools.createRoute("compress")
                "image_resize" -> ImageTools.createRoute("resize")
                "image_convert" -> ImageTools.createRoute("convert")
                "image_metadata" -> ImageTools.createRoute("strip_metadata")
                else -> fromToolId(toolId).route
            }
        }
        
        /**
         * Returns the Screen object for a given feature title.
         * Used for legacy HomeScreen compatibility.
         */
        fun fromFeatureTitle(title: String): Screen {
            return when (title) {
                "Merge PDFs" -> Merge
                "Split PDF" -> Split
                "Compress PDF" -> Compress
                "Images to PDF" -> Convert
                "PDF to Images" -> PdfToImage
                "Extract Pages" -> Extract
                "Rotate Pages" -> Rotate
                "Add Security" -> Security
                "View Metadata" -> Metadata
                "Page Numbers" -> PageNumber
                "Organize Pages" -> Organize
                "Unlock PDF" -> Unlock
                "Repair PDF" -> Repair
                "HTML to PDF" -> HtmlToPdf
                "Doc to PDF" -> DocToPdf
                "View Document" -> DocViewer
                "Extract Text" -> ExtractText
                "Add Watermark" -> Watermark
                "Flatten PDF" -> Flatten
                "Sign PDF" -> SignPdf
                "Fill Forms" -> FillForms
                "Annotate PDF" -> Annotate
                "Scan to PDF" -> ScanToPdf
                "OCR" -> Ocr
                "Print Studio" -> PrintStudio
                "Print & Imposition" -> PrintStudio
                "Image Tools" -> ImageTools
                else -> Tools
            }
        }
    }
}
