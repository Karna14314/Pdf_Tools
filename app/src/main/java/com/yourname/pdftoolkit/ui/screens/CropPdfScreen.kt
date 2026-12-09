package com.yourname.pdftoolkit.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yourname.pdftoolkit.R
import com.yourname.pdftoolkit.data.FileManager
import com.yourname.pdftoolkit.data.HistoryManager
import com.yourname.pdftoolkit.data.OperationType
import com.yourname.pdftoolkit.data.PdfFileInfo
import com.yourname.pdftoolkit.domain.operations.PdfCropper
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropPdfScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedFile by remember { mutableStateOf<PdfFileInfo?>(null) }
    var leftPct by remember { mutableFloatStateOf(0.05f) }
    var topPct by remember { mutableFloatStateOf(0.05f) }
    var rightPct by remember { mutableFloatStateOf(0.05f) }
    var bottomPct by remember { mutableFloatStateOf(0.05f) }
    var useCustomLocation by remember { mutableStateOf(false) }

    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var showResult by remember { mutableStateOf(false) }
    var resultSuccess by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultUri by remember { mutableStateOf<Uri?>(null) }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { selectedFile = FileManager.getFileInfo(context, it) }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { saveUri ->
        val file = selectedFile ?: return@rememberLauncherForActivityResult
        if (saveUri != null) {
            scope.launch {
                isProcessing = true
                progress = 0f
                val res = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(saveUri)?.use { out ->
                        PdfCropper().cropPdf(
                            context = context,
                            inputUri = file.uri,
                            outputStream = out,
                            leftPct = leftPct,
                            topPct = topPct,
                            rightPct = rightPct,
                            bottomPct = bottomPct,
                            onProgress = { progress = it }
                        )
                    }
                }
                isProcessing = false
                if (res?.success == true) {
                    resultSuccess = true
                    resultUri = saveUri
                    resultMessage = "Cropped ${res.pagesCropped} page(s)."
                    HistoryManager.recordSuccess(
                        context = context,
                        operationType = OperationType.ORGANIZE,
                        inputFileName = file.name,
                        outputFileName = file.name,
                        outputFileUri = saveUri,
                        details = resultMessage
                    )
                } else {
                    resultSuccess = false
                    resultMessage = res?.errorMessage ?: "Crop failed"
                }
                showResult = true
            }
        }
    }

    fun cropToDefaultLocation() {
        val file = selectedFile ?: return
        scope.launch {
            isProcessing = true
            progress = 0f
            val baseName = file.name.removeSuffix(".pdf")
            val outName = "${baseName}_cropped.pdf"
            val outputResult = withContext(Dispatchers.IO) {
                OutputFolderManager.createOutputStream(context, outName)
            }
            if (outputResult != null) {
                val res = PdfCropper().cropPdf(
                    context = context,
                    inputUri = file.uri,
                    outputStream = outputResult.outputStream,
                    leftPct = leftPct,
                    topPct = topPct,
                    rightPct = rightPct,
                    bottomPct = bottomPct,
                    onProgress = { progress = it }
                )
                withContext(Dispatchers.IO) { outputResult.outputStream.close() }
                if (res.success) {
                    resultSuccess = true
                    resultUri = outputResult.outputFile.contentUri
                    resultMessage = "Cropped ${res.pagesCropped} page(s)."
                    HistoryManager.recordSuccess(
                        context = context,
                        operationType = OperationType.ORGANIZE,
                        inputFileName = file.name,
                        outputFileName = outputResult.outputFile.fileName,
                        outputFileUri = outputResult.outputFile.contentUri,
                        details = resultMessage
                    )
                } else {
                    resultSuccess = false
                    resultMessage = res.errorMessage ?: "Crop failed"
                }
            } else {
                resultSuccess = false
                resultMessage = "Cannot create output file"
            }
            isProcessing = false
            showResult = true
        }
    }

    Scaffold(
        topBar = {
            ToolTopBar(
                title = "Crop PDF",
                onNavigateBack = onNavigateBack
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedCard(
                onClick = { pdfPickerLauncher.safeLaunch(arrayOf("application/pdf"), context) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedFile?.name ?: "Select PDF to crop",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (selectedFile != null) {
                            Text(
                                text = selectedFile!!.formattedSize,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = { pdfPickerLauncher.safeLaunch(arrayOf("application/pdf"), context) }) {
                        Text(if (selectedFile == null) stringResource(R.string.action_select) else "Change")
                    }
                }
            }

            if (selectedFile != null) {
                // Visual crop box preview
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Margin Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Box(
                            modifier = Modifier
                                .width(140.dp)
                                .height(198.dp)
                                .background(Color.White)
                                .border(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = (140f * leftPct).dp,
                                        top = (198f * topPct).dp,
                                        end = (140f * rightPct).dp,
                                        bottom = (198f * bottomPct).dp
                                    )
                                    .border(2.dp, MaterialTheme.colorScheme.primary)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                            )
                        }
                        CropSliderRow("Left", leftPct) { leftPct = it }
                        CropSliderRow("Top", topPct) { topPct = it }
                        CropSliderRow("Right", rightPct) { rightPct = it }
                        CropSliderRow("Bottom", bottomPct) { bottomPct = it }
                    }
                }

                SaveLocationSelector(
                    useCustomLocation = useCustomLocation,
                    onUseCustomLocationChange = { useCustomLocation = it }
                )

                if (isProcessing) {
                    OperationProgress(progress = progress, message = "Cropping PDF...")
                } else {
                    ActionButton(
                        text = "Crop PDF",
                        icon = Icons.Default.Crop,
                        onClick = {
                            if (useCustomLocation) {
                                val baseName = selectedFile!!.name.removeSuffix(".pdf")
                                saveLauncher.safeLaunch("${baseName}_cropped.pdf", context)
                            } else {
                                cropToDefaultLocation()
                            }
                        },
                        enabled = true
                    )
                }
            }
        }
    }

    if (showResult) {
        ResultDialog(
            isSuccess = resultSuccess,
            title = if (resultSuccess) "PDF Cropped" else "Crop Failed",
            message = resultMessage,
            onDismiss = { showResult = false },
            onAction = if (resultSuccess && resultUri != null) {
                {
                    showResult = false
                    scope.launch(Dispatchers.IO) { FileOpener.openPdf(context, resultUri!!) }
                }
            } else null,
            actionText = stringResource(R.string.action_open_pdf)
        )
    }
}

@Composable
private fun CropSliderRow(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..0.4f
        )
    }
}
