package com.yourname.pdftoolkit.ui.screens
import com.yourname.pdftoolkit.util.safeLaunch

import androidx.compose.ui.res.stringResource
import com.yourname.pdftoolkit.R

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import com.yourname.pdftoolkit.ui.components.PdfThumbnailGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yourname.pdftoolkit.data.FileManager
import com.yourname.pdftoolkit.data.HistoryManager
import com.yourname.pdftoolkit.data.OperationType
import com.yourname.pdftoolkit.data.PdfFileInfo
import com.yourname.pdftoolkit.domain.operations.PdfOrganizer
import com.yourname.pdftoolkit.domain.operations.PdfSplitter
import com.yourname.pdftoolkit.ui.components.*
import com.yourname.pdftoolkit.util.ExceptionHandler
import com.yourname.pdftoolkit.util.FileOpener
import com.yourname.pdftoolkit.util.LowMemoryException
import com.yourname.pdftoolkit.util.OutputFolderManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * Split modes available in the UI.
 */
private enum class SplitMode(val title: String, val description: String) {
    EXTRACT_RANGE("Extract Range", "Extract a range of pages to a new PDF"),
    ALL_PAGES("All Pages", "Split into individual pages (1 file per page)"),
    SPECIFIC_PAGES("Specific Pages", "Extract specific page numbers"),
    VISUAL_SELECT("Visual Selection", "Select specific pages visually from a preview")
}

/**
 * Screen for splitting PDF files.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pdfSplitter = remember { PdfSplitter() }
    val organizer = remember { PdfOrganizer() }
    
    // State
    var selectedFile by remember { mutableStateOf<PdfFileInfo?>(null) }
    var pageCount by remember { mutableStateOf(0) }
    var selectedMode by remember { mutableStateOf(SplitMode.EXTRACT_RANGE) }
    var settingsLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        com.yourname.pdftoolkit.util.ToolSettingsStore.loadString(context, "split", "mode")?.let { saved ->
            runCatching { SplitMode.valueOf(saved) }.getOrNull()?.let { selectedMode = it }
        }
        settingsLoaded = true
    }
    LaunchedEffect(selectedMode, settingsLoaded) {
        if (!settingsLoaded) return@LaunchedEffect
        com.yourname.pdftoolkit.util.ToolSettingsStore.saveString(context, "split", "mode", selectedMode.name)
    }
    var startPage by remember { mutableStateOf("1") }
    var endPage by remember { mutableStateOf("1") }
    var specificPages by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var showResult by remember { mutableStateOf(false) }
    var resultSuccess by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showMultiOutputScreen by remember { mutableStateOf(false) }
    var useCustomLocation by remember { mutableStateOf(false) }
    
    // Visual Split Selection State
    var pages by remember { mutableStateOf<List<ReorderablePage>>(emptyList()) }
    var isLoadingThumbnails by remember { mutableStateOf(false) }
    var selectedVisualPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    
    // Sequential background-threaded thumbnail loading for Visual Split

    
    // File picker launcher - with PDF MIME type filter
    val pickPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            // Validate PDF file
            val mimeType = context.contentResolver.getType(uri)
            if (mimeType != "application/pdf") {
                // Invalid file type - ignore or show error
                return@let
            }
            val fileInfo = FileManager.getFileInfo(context, uri)
            selectedFile = fileInfo
            
            scope.launch {
                try {
                    pageCount = pdfSplitter.getPageCount(context, uri)
                    endPage = pageCount.toString()
                } catch (e: LowMemoryException) {
                    selectedFile = null
                    pageCount = 0
                    resultSuccess = false
                    resultMessage = ExceptionHandler.getErrorMessage(e)
                    showResult = true
                }
            }
        }
    }
    
    // Save file launcher (for custom location - only for single output modes)
    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { outputUri ->
            performSplit(
                context = context,
                scope = scope,
                pdfSplitter = pdfSplitter,
                file = selectedFile!!,
                selectedMode = selectedMode,
                startPage = startPage,
                endPage = endPage,
                specificPages = specificPages,
                selectedVisualPages = selectedVisualPages,
                pageCount = pageCount,
                outputUri = outputUri,
                onProgress = { progress = it },
                onProcessing = { isProcessing = it },
                onResult = { success, message, uris ->
                    resultSuccess = success
                    resultMessage = message
                    resultUris = uris
                    showResult = true
                }
            )
        }
    }
    
    // Function to split with default location
    fun splitWithDefaultLocation() {
        scope.launch {
            isProcessing = true
            progress = 0f
            val originalFile = selectedFile!!
            
            // Handle ALL_PAGES mode separately to create multiple files
            if (selectedMode == SplitMode.ALL_PAGES) {
                val outputUris = mutableListOf<Uri>()
                val outputFiles = mutableListOf<java.io.File>()
                var success = false
                var message = ""
                
                val result = withContext(Dispatchers.IO) {
                    try {
                        val splitResult = pdfSplitter.splitAllPages(
                            context = context,
                            inputUri = originalFile.uri,
                            outputCallback = { pageNumber, inputStream ->
                                // Save each page to a separate file
                                val fileName = "${originalFile.name.removeSuffix(".pdf")}_page_$pageNumber.pdf"
                                val outputFileResult = OutputFolderManager.createOutputStream(context, fileName)
                                
                                if (outputFileResult != null) {
                                    outputFiles.add(outputFileResult.outputFile.file)
                                    inputStream.use { pageIn ->
                                        outputFileResult.outputStream.use { pageOut ->
                                            pageIn.copyTo(pageOut)
                                        }
                                    }
                                    outputUris.add(outputFileResult.outputFile.contentUri)
                                } else {
                                    inputStream.close()
                                }
                            },
                            onProgress = { progress = it }
                        )
                        
                        splitResult.fold(
                            onSuccess = { splitStats ->
                                success = true
                                message = "Successfully created ${splitStats.totalFilesCreated} PDF files"
                            },
                            onFailure = { error ->
                                outputFiles.forEach { runCatching { it.delete() } }
                                outputUris.clear()
                                success = false
                                message = ExceptionHandler.getErrorMessage(error)
                            }
                        )
                    } catch (e: Exception) {
                        outputFiles.forEach { runCatching { it.delete() } }
                        outputUris.clear()
                        success = false
                        message = ExceptionHandler.getErrorMessage(e)
                    }
                }
                
                resultSuccess = success
                resultMessage = message
                resultUris = outputUris
                
                // Record in history with multiple outputs
                if (success && outputUris.isNotEmpty()) {
                    HistoryManager.recordSuccess(
                        context = context,
                        operationType = OperationType.SPLIT,
                        inputFileName = originalFile.name,
                        outputFileUri = outputUris.firstOrNull(),
                        outputFileUris = outputUris,
                        outputFileName = "${originalFile.name.removeSuffix(".pdf")}_pages.pdf",
                        details = "Split into ${outputUris.size} individual pages"
                    )
                } else if (!success) {
                    HistoryManager.recordFailure(
                        context = context,
                        operationType = OperationType.SPLIT,
                        inputFileName = originalFile.name,
                        errorMessage = message
                    )
                }
                
                isProcessing = false
                if (success && outputUris.size > 1) {
                    showMultiOutputScreen = true
                } else {
                    showResult = true
                }
            } else {
                // Handle single output modes (EXTRACT_RANGE, SPECIFIC_PAGES)
                val result = withContext(Dispatchers.IO) {
                    var createdFile: java.io.File? = null
                    try {
                        val fileName = FileManager.generateOutputFileName("split")
                        val outputResult = OutputFolderManager.createOutputStream(context, fileName)
                        
                        if (outputResult != null) {
                            createdFile = outputResult.outputFile.file
                            val file = selectedFile!!
                            val pages = when (selectedMode) {
                                SplitMode.EXTRACT_RANGE -> {
                                    val start = startPage.toIntOrNull() ?: 1
                                    val end = endPage.toIntOrNull() ?: pageCount
                                    (start..end).toList()
                                }
                                SplitMode.SPECIFIC_PAGES -> parsePageNumbers(specificPages, pageCount)
                                SplitMode.VISUAL_SELECT -> selectedVisualPages.toList().sorted()
                                SplitMode.ALL_PAGES -> (1..pageCount).toList() // Won't reach here
                            }
                            
                            val splitResult = outputResult.outputStream.use { outStream ->
                                pdfSplitter.extractPages(
                                    context = context,
                                    inputUri = file.uri,
                                    pageNumbers = pages,
                                    outputStream = outStream,
                                    onProgress = { progress = it }
                                )
                            }
                            
                            splitResult.fold(
                                onSuccess = { count ->
                                    Triple(true, "Successfully extracted $count pages\n\nSaved to: ${OutputFolderManager.getOutputFolderPath(context)}/${outputResult.outputFile.fileName}", listOf(outputResult.outputFile.contentUri))
                                },
                                onFailure = { error ->
                                    outputResult.outputFile.file.delete()
                                    Triple(false, ExceptionHandler.getErrorMessage(error), emptyList())
                                }
                            )
                        } else {
                            Triple(false, "Cannot create output file", emptyList())
                        }
                    } catch (e: Exception) {
                        createdFile?.delete()
                        Triple(false, ExceptionHandler.getErrorMessage(e), emptyList())
                    }
                }
                
                resultSuccess = result.first
                resultMessage = result.second
                resultUris = result.third
                
                // Record in history
                if (resultSuccess && result.third.isNotEmpty()) {
                    HistoryManager.recordSuccess(
                        context = context,
                        operationType = OperationType.SPLIT,
                        inputFileName = originalFile.name,
                        outputFileUri = result.third.firstOrNull(),
                        outputFileUris = result.third,
                        outputFileName = "split_${originalFile.name}",
                        details = "Extracted pages from PDF"
                    )
                } else if (!resultSuccess) {
                    HistoryManager.recordFailure(
                        context = context,
                        operationType = OperationType.SPLIT,
                        inputFileName = originalFile.name,
                        errorMessage = result.second
                    )
                }
                
                isProcessing = false
                showResult = true
            }
        }
    }
    
    Scaffold(
        topBar = {
            ToolTopBar(
                title = stringResource(R.string.tool_split_pdf),
                onNavigateBack = onNavigateBack
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Content area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (selectedFile == null) {
                    EmptyState(
                        icon = Icons.Default.CallSplit,
                        title = stringResource(R.string.metadata_no_pdf_selected),
                        subtitle = stringResource(R.string.split_no_pdf_subtitle),
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (selectedMode == SplitMode.VISUAL_SELECT) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        SelectedFileHeader(
                            selectedFile = selectedFile!!,
                            pageCount = pageCount,
                            onRemove = { selectedFile = null }
                        )
                        
                        // Compact mode switcher row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Visual Selection",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = { selectedMode = SplitMode.EXTRACT_RANGE },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.split_switch_mode), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        
                        // Shortcuts Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShortcutChip(
                                text = "All",
                                onClick = { selectedVisualPages = (1..pageCount).toSet() },
                                modifier = Modifier.weight(1f)
                            )
                            ShortcutChip(
                                text = "Even",
                                onClick = { selectedVisualPages = (1..pageCount).filter { it % 2 == 0 }.toSet() },
                                modifier = Modifier.weight(1f)
                            )
                            ShortcutChip(
                                text = "Odd",
                                onClick = { selectedVisualPages = (1..pageCount).filter { it % 2 != 0 }.toSet() },
                                modifier = Modifier.weight(1f)
                            )
                            ShortcutChip(
                                text = "Clear",
                                onClick = { selectedVisualPages = emptySet() },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        
                        // Grid of page previews
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            PdfThumbnailGrid(
                                uri = selectedFile!!.uri,
                                pageCount = pageCount,
                                selectedPages = selectedVisualPages,
                                onPageSelected = { pageNum ->
                                    selectedVisualPages = if (selectedVisualPages.contains(pageNum)) {
                                        selectedVisualPages - pageNum
                                    } else {
                                        selectedVisualPages + pageNum
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        
                        // Save location selector
                        SaveLocationSelector(
                            useCustomLocation = useCustomLocation,
                            onUseCustomLocationChange = { useCustomLocation = it }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(vertical = 16.dp)
                    ) {
                        // Selected file info
                        item {
                            SelectedFileHeader(
                                selectedFile = selectedFile!!,
                                pageCount = pageCount,
                                onRemove = { selectedFile = null }
                            )
                        }
                        
                        // Split mode selection
                        item {
                            Text(
                                text = "Split Mode",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        item {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SplitMode.entries.forEach { mode ->
                                    SplitModeOption(
                                        mode = mode,
                                        isSelected = selectedMode == mode,
                                        onClick = { selectedMode = mode }
                                    )
                                }
                            }
                        }
                        
                        // Mode-specific options
                        item {
                            when (selectedMode) {
                                SplitMode.EXTRACT_RANGE -> {
                                    RangeInput(
                                        startPage = startPage,
                                        endPage = endPage,
                                        maxPages = pageCount,
                                        onStartChange = { startPage = it },
                                        onEndChange = { endPage = it }
                                    )
                                }
                                SplitMode.SPECIFIC_PAGES -> {
                                    SpecificPagesInput(
                                        value = specificPages,
                                        onChange = { specificPages = it },
                                        maxPages = pageCount
                                    )
                                }
                                SplitMode.ALL_PAGES -> {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = "This will create $pageCount separate PDF files, one for each page.",
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                    }
                                }
                                else -> {} // Should not be reached since VISUAL_SELECT is handled separately
                            }
                        }
                        
                        // Save location option
                        item {
                            SaveLocationSelector(
                                useCustomLocation = useCustomLocation,
                                onUseCustomLocationChange = { useCustomLocation = it }
                            )
                        }
                    }
                }
                
                // Progress overlay
                if (isProcessing) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                OperationProgress(
                                    progress = progress,
                                    message = "Extracting pages..."
                                )
                            }
                        }
                    }
                }
            }
            
            // Bottom action area
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    if (selectedFile == null) {
                        ActionButton(
                            text = "Select PDF",
                            onClick = {
                                pickPdfLauncher.safeLaunch(arrayOf("application/pdf"), context)
                            },
                            icon = Icons.Default.FolderOpen
                        )
                    } else {
                        val pageInfo = when (selectedMode) {
                            SplitMode.EXTRACT_RANGE -> {
                                val start = startPage.toIntOrNull() ?: 1
                                val end = endPage.toIntOrNull() ?: pageCount
                                "${(end - start + 1).coerceAtLeast(0)} pages"
                            }
                            SplitMode.SPECIFIC_PAGES -> {
                                "${parsePageNumbers(specificPages, pageCount).size} pages"
                            }
                            SplitMode.VISUAL_SELECT -> {
                                "${selectedVisualPages.size} pages"
                            }
                            SplitMode.ALL_PAGES -> "$pageCount files"
                        }
                        
                        ActionButton(
                            text = "Split ($pageInfo)",
                            onClick = {
                                if (useCustomLocation) {
                                    val fileName = FileManager.generateOutputFileName("split")
                                    savePdfLauncher.safeLaunch(fileName, context)
                                } else {
                                    splitWithDefaultLocation()
                                }
                            },
                            enabled = isValidInput(selectedMode, startPage, endPage, specificPages, selectedVisualPages, pageCount),
                            isLoading = isProcessing,
                            icon = Icons.Default.CallSplit
                        )
                    }
                }
            }
        }
    }
    
    // Result dialog with View option (for single output)
    if (showResult) {
        ResultDialog(
            isSuccess = resultSuccess,
            title = if (resultSuccess) "Split Complete" else "Split Failed",
            message = resultMessage,
            onDismiss = { 
                showResult = false
                resultUris = emptyList()
            },
            onAction = resultUris.firstOrNull()?.let { uri ->
                { scope.launch(Dispatchers.IO) { FileOpener.openPdf(context, uri) } }
            },
            actionText = stringResource(R.string.action_open_pdf),
            currentFileName = resultUris.firstOrNull()?.lastPathSegment,
            onRename = if (!useCustomLocation && resultUris.size == 1) {
                { newName ->
                    resultUris.firstOrNull()?.let { uri ->
                        OutputFolderManager.renameOutputUri(context, uri, newName)?.let { renamed ->
                            resultUris = listOf(renamed.contentUri)
                            resultMessage = resultMessage.replace(uri.lastPathSegment ?: "", renamed.fileName)
                        }
                    }
                }
            } else null
        )
    }
    
    // Multi-output result screen (for ALL_PAGES mode)
    if (showMultiOutputScreen && resultUris.isNotEmpty()) {
        MultiOutputResultScreen(
            title = stringResource(R.string.split_all_pages_title),
            outputUris = resultUris,
            isImageOutput = false,
            onNavigateBack = { 
                showMultiOutputScreen = false
                resultUris = emptyList()
                selectedFile = null
            }
        )
    }
}

private fun performSplit(
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    pdfSplitter: PdfSplitter,
    file: PdfFileInfo,
    selectedMode: SplitMode,
    startPage: String,
    endPage: String,
    specificPages: String,
    selectedVisualPages: Set<Int>,
    pageCount: Int,
    outputUri: Uri,
    onProgress: (Float) -> Unit,
    onProcessing: (Boolean) -> Unit,
    onResult: (Boolean, String, List<Uri>) -> Unit
) {
    scope.launch {
        onProcessing(true)
        onProgress(0f)
        
        val outputStream = context.contentResolver.openOutputStream(outputUri)
        if (outputStream != null) {
            val pages = when (selectedMode) {
                SplitMode.EXTRACT_RANGE -> {
                    val start = startPage.toIntOrNull() ?: 1
                    val end = endPage.toIntOrNull() ?: pageCount
                    (start..end).toList()
                }
                SplitMode.SPECIFIC_PAGES -> parsePageNumbers(specificPages, pageCount)
                SplitMode.VISUAL_SELECT -> selectedVisualPages.toList().sorted()
                SplitMode.ALL_PAGES -> (1..pageCount).toList()
            }
            
            val result = outputStream.use { outStream ->
                pdfSplitter.extractPages(
                    context = context,
                    inputUri = file.uri,
                    pageNumbers = pages,
                    outputStream = outStream,
                    onProgress = onProgress
                )
            }
            
            result.fold(
                onSuccess = { count ->
                    onResult(true, "Successfully extracted $count pages", listOf(outputUri))
                },
                onFailure = { error ->
                    runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, outputUri) }
                    onResult(false, ExceptionHandler.getErrorMessage(error), emptyList())
                }
            )
        } else {
            onResult(false, "Cannot create output file", emptyList())
        }
        
        onProcessing(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitModeOption(
    mode: SplitMode,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = mode.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = mode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RangeInput(
    startPage: String,
    endPage: String,
    maxPages: Int,
    onStartChange: (String) -> Unit,
    onEndChange: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Page Range (1 - $maxPages)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = startPage,
                    onValueChange = onStartChange,
                    label = { Text(stringResource(R.string.split_from)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                
                Text("to", style = MaterialTheme.typography.bodyMedium)
                
                OutlinedTextField(
                    value = endPage,
                    onValueChange = onEndChange,
                    label = { Text(stringResource(R.string.split_to)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }
        }
    }
}

@Composable
private fun SpecificPagesInput(
    value: String,
    onChange: (String) -> Unit,
    maxPages: Int
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(stringResource(R.string.split_page_numbers)) },
                placeholder = { Text(stringResource(R.string.split_placeholder)) },
                supportingText = { Text("Enter page numbers or ranges (1 - $maxPages)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
    }
}

/**
 * Parse page numbers from input string.
 * Supports formats: "1, 3, 5-8, 10"
 */
private fun parsePageNumbers(input: String, maxPages: Int): List<Int> {
    if (input.isBlank()) return emptyList()
    
    val pages = mutableSetOf<Int>()
    
    input.split(",").forEach { part ->
        val trimmed = part.trim()
        if (trimmed.contains("-")) {
            val range = trimmed.split("-")
            if (range.size == 2) {
                val start = range[0].trim().toIntOrNull() ?: return@forEach
                val end = range[1].trim().toIntOrNull() ?: return@forEach
                if (start in 1..maxPages && end in 1..maxPages) {
                    pages.addAll(start..end)
                }
            }
        } else {
            val page = trimmed.toIntOrNull()
            if (page != null && page in 1..maxPages) {
                pages.add(page)
            }
        }
    }
    
    return pages.sorted()
}

private fun isValidInput(
    mode: SplitMode,
    startPage: String,
    endPage: String,
    specificPages: String,
    selectedVisualPages: Set<Int>,
    pageCount: Int
): Boolean {
    return when (mode) {
        SplitMode.EXTRACT_RANGE -> {
            val start = startPage.toIntOrNull() ?: return false
            val end = endPage.toIntOrNull() ?: return false
            start in 1..pageCount && end in 1..pageCount && start <= end
        }
        SplitMode.SPECIFIC_PAGES -> {
            parsePageNumbers(specificPages, pageCount).isNotEmpty()
        }
        SplitMode.VISUAL_SELECT -> {
            selectedVisualPages.isNotEmpty()
        }
        SplitMode.ALL_PAGES -> true
    }
}

@Composable
private fun SelectedFileHeader(
    selectedFile: PdfFileInfo,
    pageCount: Int,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedFile.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "$pageCount pages • ${selectedFile.formattedSize}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_remove),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun ShortcutChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Box(
            modifier = Modifier
                .padding(vertical = 8.dp)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

