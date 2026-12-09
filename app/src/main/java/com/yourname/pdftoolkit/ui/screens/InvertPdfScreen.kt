package com.yourname.pdftoolkit.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yourname.pdftoolkit.R
import com.yourname.pdftoolkit.data.FileManager
import com.yourname.pdftoolkit.data.HistoryManager
import com.yourname.pdftoolkit.data.OperationType
import com.yourname.pdftoolkit.data.PdfFileInfo
import com.yourname.pdftoolkit.domain.operations.PdfColorInverter
import com.yourname.pdftoolkit.ui.components.ActionButton
import com.yourname.pdftoolkit.ui.components.OperationProgress
import com.yourname.pdftoolkit.ui.components.ResultDialog
import com.yourname.pdftoolkit.ui.components.SaveLocationSelector
import com.yourname.pdftoolkit.ui.components.ToolTopBar
import com.yourname.pdftoolkit.util.FileOpener
import com.yourname.pdftoolkit.util.OutputFolderManager
import com.yourname.pdftoolkit.util.safeLaunch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screen for inverting PDF page colors (light <-> dark).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvertPdfScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFile by remember { mutableStateOf<PdfFileInfo?>(null) }
    var useCustomLocation by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var showResult by remember { mutableStateOf(false) }
    var resultSuccess by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultUri by remember { mutableStateOf<Uri?>(null) }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            selectedFile = FileManager.getFileInfo(context, it)
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { outputUri ->
        val input = selectedFile ?: return@rememberLauncherForActivityResult
        if (outputUri != null) {
            scope.launch {
                isProcessing = true
                progress = 0f
                val res = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        PdfColorInverter.invertPdf(
                            context = context,
                            inputUri = input.uri,
                            outputStream = out,
                            onProgress = { progress = it }
                        )
                    } ?: Result.failure(IllegalStateException("Cannot create output file"))
                }
                isProcessing = false
                res.fold(
                    onSuccess = { pages ->
                        resultSuccess = true
                        resultUri = outputUri
                        resultMessage = "Inverted $pages page(s) successfully."
                        HistoryManager.recordSuccess(
                            context = context,
                            operationType = OperationType.CONVERT,
                            inputFileName = input.name,
                            outputFileName = "inverted_${input.name}",
                            outputFileUri = outputUri,
                            details = "Inverted $pages pages"
                        )
                    },
                    onFailure = { e ->
                        resultSuccess = false
                        resultUri = null
                        resultMessage = e.message ?: "Failed to invert PDF"
                    }
                )
                showResult = true
            }
        }
    }

    fun invertToDefaultFolder() {
        val input = selectedFile ?: return
        scope.launch {
            isProcessing = true
            progress = 0f
            val outputResult = withContext(Dispatchers.IO) {
                val fileName = FileManager.generateOutputFileName("inverted")
                OutputFolderManager.createOutputStream(context, fileName)
            }
            if (outputResult == null) {
                isProcessing = false
                resultSuccess = false
                resultMessage = "Cannot create output file"
                showResult = true
                return@launch
            }
            val res = withContext(Dispatchers.IO) {
                try {
                    val r = PdfColorInverter.invertPdf(
                        context = context,
                        inputUri = input.uri,
                        outputStream = outputResult.outputStream,
                        onProgress = { progress = it }
                    )
                    outputResult.outputStream.close()
                    r
                } catch (e: Exception) {
                    try { outputResult.outputStream.close() } catch (_: Exception) {}
                    Result.failure(e)
                }
            }
            isProcessing = false
            res.fold(
                onSuccess = { pages ->
                    resultSuccess = true
                    resultUri = outputResult.outputFile.contentUri
                    resultMessage = "Inverted $pages page(s).\n\nSaved to: ${OutputFolderManager.getOutputFolderPath(context)}/${outputResult.outputFile.fileName}"
                    HistoryManager.recordSuccess(
                        context = context,
                        operationType = OperationType.CONVERT,
                        inputFileName = input.name,
                        outputFileName = outputResult.outputFile.fileName,
                        outputFileUri = outputResult.outputFile.contentUri,
                        details = "Inverted $pages pages"
                    )
                },
                onFailure = { e ->
                    outputResult.outputFile.file.delete()
                    resultSuccess = false
                    resultUri = null
                    resultMessage = e.message ?: "Failed to invert PDF"
                }
            )
            showResult = true
        }
    }

    Scaffold(
        topBar = {
            ToolTopBar(
                title = stringResource(R.string.tool_invert_pdf),
                onNavigateBack = onNavigateBack
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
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
                            text = "Select PDF to Invert",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Inverts page colors (white ↔ black) for comfortable dark-mode reading or saving ink.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { pdfPickerLauncher.safeLaunch(arrayOf("application/pdf"), context) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(selectedFile?.name ?: "Choose PDF File")
                        }
                    }
                }

                if (selectedFile != null) {
                    SaveLocationSelector(
                        useCustomLocation = useCustomLocation,
                        onUseCustomLocationChange = { useCustomLocation = it }
                    )

                    ActionButton(
                        text = "Invert Colors",
                        onClick = {
                            if (useCustomLocation) {
                                saveLauncher.safeLaunch(FileManager.generateOutputFileName("inverted"), context)
                            } else {
                                invertToDefaultFolder()
                            }
                        },
                        enabled = !isProcessing,
                        icon = Icons.Default.InvertColors
                    )
                }
            }

            if (isProcessing) {
                OperationProgress(
                    progress = progress,
                    message = "Inverting PDF colors..."
                )
            }
        }
    }

    if (showResult) {
        ResultDialog(
            isSuccess = resultSuccess,
            title = if (resultSuccess) "Invert Complete" else "Invert Failed",
            message = resultMessage,
            onDismiss = {
                showResult = false
                resultUri = null
            },
            onAction = resultUri?.let { uri ->
                { scope.launch(Dispatchers.IO) { FileOpener.openPdf(context, uri) } }
            },
            actionText = stringResource(R.string.action_open_pdf),
            currentFileName = resultUri?.lastPathSegment,
            onRename = if (!useCustomLocation) {
                { newName ->
                    resultUri?.let { uri ->
                        OutputFolderManager.renameOutputUri(context, uri, newName)?.let { renamed ->
                            resultUri = renamed.contentUri
                            resultMessage = resultMessage.replace(uri.lastPathSegment ?: "", renamed.fileName)
                        }
                    }
                }
            } else null
        )
    }
}
