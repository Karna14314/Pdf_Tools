package com.yourname.pdftoolkit.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.yourname.pdftoolkit.data.SafUriManager
import com.yourname.pdftoolkit.ui.navigation.AppNavigation
import com.yourname.pdftoolkit.ui.theme.PDFToolkitTheme
import com.yourname.pdftoolkit.util.CacheManager
import com.yourname.pdftoolkit.util.RatingManager
import com.yourname.pdftoolkit.util.ReviewHelper
import com.yourname.pdftoolkit.util.LanguageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Main entry point for the PDF Toolkit app.
 * Handles intent-based PDF opening and sets up navigation.
 * 
 * IMPORTANT: This activity properly handles SAF URIs for Android 10+ compliance.
 * Files opened from external apps are either:
 * 1. Accessed directly if persistable permission can be taken
 * 2. Copied to cache and accessed via FileProvider if direct access fails
 */
class MainActivity : AppCompatActivity() {
    
    companion object {
        private const val TAG = "MainActivity"
    }
    
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private var pendingPdfUri: Uri? = null
    private var pendingPdfName: String? = null
    private var pendingIsLoading: Boolean = false
    private var pendingDocUri: Uri? = null
    private var pendingDocName: String? = null
    private var pendingShareUri: Uri? = null
    private var pendingShareName: String? = null

    // Compose state holders for handling intents while app is running
    private var pdfUriState: androidx.compose.runtime.MutableState<Uri?>? = null
    private var pdfNameState: androidx.compose.runtime.MutableState<String?>? = null
    private var isLoadingState: androidx.compose.runtime.MutableState<Boolean>? = null
    private var docUriState: androidx.compose.runtime.MutableState<Uri?>? = null
    private var docNameState: androidx.compose.runtime.MutableState<String?>? = null
    private var shareUriState: androidx.compose.runtime.MutableState<Uri?>? = null
    private var shareNameState: androidx.compose.runtime.MutableState<String?>? = null
    
    override fun onCreate(savedInstanceState: Bundle?) {
        // Language is already applied by PdfToolkitApplication.onCreate() before any
        // Activity is created — calling initializeLanguage() again here duplicated a
        // blocking DataStore disk read on the main thread every cold start, adding to
        // the perceived language-switch delay. Do not re-initialize here.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        
        // Handle intent if app is opened with a PDF
        // This MUST happen before setContent so pendingPdfUri is set
        try {
            handleIntent(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error handling intent in onCreate", e)
        }
        
        Log.d(TAG, "onCreate: After handleIntent, pendingPdfUri=$pendingPdfUri, pendingPdfName=$pendingPdfName, pendingIsLoading=$pendingIsLoading")
        
        setContent {
            PDFToolkitTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    
                    // Initialize state with pending values (set by handleIntent)
                    val pdfUri = remember { mutableStateOf(pendingPdfUri) }
                    val pdfName = remember { mutableStateOf(pendingPdfName) }
                    val isLoading = remember { mutableStateOf(pendingIsLoading) }
                    val docUri = remember { mutableStateOf(pendingDocUri) }
                    val docName = remember { mutableStateOf(pendingDocName) }
                    val shareUri = remember { mutableStateOf(pendingShareUri) }
                    val shareName = remember { mutableStateOf(pendingShareName) }

                    // Store references for onNewIntent updates
                    pdfUriState = pdfUri
                    pdfNameState = pdfName
                    docUriState = docUri
                    docNameState = docName
                    isLoadingState = isLoading
                    shareUriState = shareUri
                    shareNameState = shareName
                    
                    // Observe rating request
                    LaunchedEffect(Unit) {
                        RatingManager.showRatingRequest.collect { shouldShow ->
                            if (shouldShow) {
                                ReviewHelper.showReview(this@MainActivity)
                            }
                        }
                    }

                    Log.d(TAG, "Composing AppNavigation with initialPdfUri=${pdfUri.value}, initialPdfName=${pdfName.value}, isLoading=${isLoading.value}")
                    
                    if (isLoading.value) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    } else {
                        AppNavigation(
                            navController = navController,
                            modifier = Modifier.fillMaxSize(),
                            initialPdfUri = pdfUri.value,
                            initialPdfName = pdfName.value,
                            initialDocUri = docUri.value,
                            initialDocName = docName.value
                        )

                        val incomingShareUri = shareUri.value
                        if (incomingShareUri != null) {
                            val incomingShareName = shareName.value ?: "Shared PDF"
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = {
                                    shareUri.value = null
                                    shareName.value = null
                                },
                                title = { androidx.compose.material3.Text("Open Shared PDF With") },
                                text = {
                                    androidx.compose.foundation.layout.Column {
                                        androidx.compose.material3.Text(
                                            text = incomingShareName,
                                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        androidx.compose.foundation.layout.Spacer(modifier = androidx.compose.ui.Modifier.height(8.dp))
                                        val chooserActions = listOf(
                                            "View PDF" to {
                                                pdfUri.value = incomingShareUri
                                                pdfName.value = incomingShareName
                                            },
                                            "Compress PDF" to {
                                                navController.navigate(
                                                    "compress?uri=${Uri.encode(incomingShareUri.toString())}&name=${Uri.encode(incomingShareName)}"
                                                )
                                            },
                                            "Add Watermark" to {
                                                navController.navigate(
                                                    "watermark?uri=${Uri.encode(incomingShareUri.toString())}&name=${Uri.encode(incomingShareName)}"
                                                )
                                            },
                                            "Split PDF" to { navController.navigate(com.yourname.pdftoolkit.ui.navigation.Screen.Split.route) },
                                            "Crop PDF" to { navController.navigate(com.yourname.pdftoolkit.ui.navigation.Screen.CropPdf.route) },
                                            "OCR / Extract Text" to { navController.navigate(com.yourname.pdftoolkit.ui.navigation.Screen.Ocr.route) },
                                            "Sign PDF" to { navController.navigate(com.yourname.pdftoolkit.ui.navigation.Screen.SignPdf.route) }
                                        )
                                        chooserActions.forEach { (label, action) ->
                                            androidx.compose.material3.TextButton(
                                                onClick = {
                                                    shareUri.value = null
                                                    shareName.value = null
                                                    action()
                                                },
                                                modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                                            ) {
                                                androidx.compose.material3.Text(
                                                    text = label,
                                                    modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                },
                                confirmButton = {},
                                dismissButton = {
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            shareUri.value = null
                                            shareName.value = null
                                        }
                                    ) {
                                        androidx.compose.material3.Text("Cancel")
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            // Clean up ALL temporary files when the activity is actually finishing
            // This prevents massive storage accumulation
            try {
                // Run in background to avoid blocking main thread
                Thread {
                    val cleared = CacheManager.clearAllTempFiles(applicationContext)
                    Log.d(TAG, "App closing: Cleared $cleared bytes of temp files")
                }.start()
            } catch (e: Exception) {
                Log.e(TAG, "Error cleaning temp files", e)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        
        // Reset pending values
        pendingPdfUri = null
        pendingPdfName = null
        pendingDocUri = null
        pendingDocName = null
        pendingShareUri = null
        pendingShareName = null

        // Handle the new intent
        try {
            handleIntent(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error handling intent in onNewIntent", e)
        }

        // Update Compose state to trigger navigation
        Log.d(TAG, "onNewIntent: Updating Compose state with PDF=$pendingPdfUri, DOC=$pendingDocUri, Loading=$pendingIsLoading")
        pdfUriState?.value = pendingPdfUri
        pdfNameState?.value = pendingPdfName
        docUriState?.value = pendingDocUri
        docNameState?.value = pendingDocName
        isLoadingState?.value = pendingIsLoading
        shareUriState?.value = pendingShareUri
        shareNameState?.value = pendingShareName
    }
    
    /**
     * Handle incoming intent to extract file URI.
     * Supports VIEW and SEND actions for PDFs.
     */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        
        Log.d(TAG, "Handling intent action: ${intent.action}, data: ${intent.data}")
        
        try {
            when (intent.action) {
                Intent.ACTION_VIEW -> {
                    intent.data?.let { uri ->
                        Log.d(TAG, "ACTION_VIEW with URI: $uri")
                        processUri(uri, intent)
                    }
                }

                Intent.ACTION_SEND -> {
                    val uri = getParcelableExtraCompat(intent)
                    uri?.let {
                        Log.d(TAG, "ACTION_SEND with URI: $it")
                        processUri(it, intent)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in handleIntent logic", e)
        }
    }
    
    /**
     * Process a URI and determine file type.
     * For ACTION_VIEW and ACTION_SEND, immediately copies file to cache synchronously
     * because these intents don't support persistable permissions.
     */
    private fun processUri(originalUri: Uri, intent: Intent) {
        var mimeType: String? = null
        try {
            mimeType = contentResolver.getType(originalUri)
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException getting MIME type for $originalUri: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Error getting MIME type for $originalUri: ${e.message}")
        }
        if (mimeType.isNullOrBlank()) {
            mimeType = intent.type
        }

        val fileName = getFileName(originalUri) ?: "document.pdf"

        Log.d(TAG, "Processing URI: $originalUri, mimeType: $mimeType, fileName: $fileName, action: ${intent.action}")

        // Word documents open in the document viewer
        if (isWordUri(originalUri, mimeType)) {
            if (intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_SEND) {
                val accessibleUri = runBlocking(Dispatchers.IO) {
                    copyToCacheSynchronous(originalUri, fileName)
                }
                pendingIsLoading = false
                isLoadingState?.value = false
                if (accessibleUri == null) {
                    Log.e(TAG, "Could not obtain access to URI: $originalUri - file will not be opened")
                } else {
                    pendingDocUri = accessibleUri
                    pendingDocName = fileName
                    docUriState?.value = accessibleUri
                    docNameState?.value = fileName
                    activityScope.launch(Dispatchers.IO) {
                        SafUriManager.addRecentFile(applicationContext, accessibleUri, intent.flags, customName = fileName)
                    }
                }
            }
            return
        }

        // Only handle PDF files
        if (!isPdfUri(originalUri, mimeType)) {
            Log.w(TAG, "Not a PDF file, ignoring: $mimeType")
            return
        }

        // For ACTION_VIEW and ACTION_SEND, copy to cache immediately before returning.
        // These intent grants are temporary; deferring the copy to a coroutine can let
        // the grant expire and cause "Cannot open input stream ... Permission may have expired".
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_SEND -> {
                Log.d(TAG, "ACTION_VIEW/SEND detected - copying to cache synchronously")

                val accessibleUri = runBlocking(Dispatchers.IO) {
                    copyToCacheSynchronous(originalUri, fileName)
                }

                pendingIsLoading = false
                isLoadingState?.value = false

                if (accessibleUri == null) {
                    Log.e(TAG, "Could not obtain access to URI: $originalUri - file will not be opened")
                } else {
                    Log.d(TAG, "Successfully copied to cache: $accessibleUri")
                    val cleanBaseName = fileName.removeSuffix(".pdf").removeSuffix(".PDF")
                    if (intent.action == Intent.ACTION_SEND) {
                        pendingShareUri = accessibleUri
                        pendingShareName = cleanBaseName
                        shareUriState?.value = accessibleUri
                        shareNameState?.value = cleanBaseName
                    } else {
                        pendingPdfUri = accessibleUri
                        pendingPdfName = cleanBaseName

                        pdfUriState?.value = accessibleUri
                        pdfNameState?.value = pendingPdfName
                    }

                    // Add to recent files for history and later access
                    activityScope.launch(Dispatchers.IO) {
                        val cleanName = if (fileName.endsWith(".pdf", ignoreCase = true)) fileName else "$fileName.pdf"
                        SafUriManager.addRecentFile(applicationContext, accessibleUri, intent.flags, customName = cleanName)
                    }
                }
                return
            }
            else -> {
                // For other intents (e.g., from internal navigation), try persistable permission first

                // Set loading state
                pendingIsLoading = true
                isLoadingState?.value = true

                lifecycleScope.launch {
                    val accessibleUri = getAccessibleUri(originalUri, intent, fileName)

                    // Update state
                    pendingIsLoading = false
                    isLoadingState?.value = false

                    if (accessibleUri == null) {
                        Log.e(TAG, "Could not obtain access to URI: $originalUri - file will not be opened")
                    } else {
                        Log.d(TAG, "Successfully got accessible URI: $accessibleUri (original was: $originalUri)")

                        pendingPdfUri = accessibleUri
                        pendingPdfName = fileName.removeSuffix(".pdf").removeSuffix(".PDF")

                        pdfUriState?.value = accessibleUri
                        pdfNameState?.value = pendingPdfName

                        Log.d(TAG, "Set pending PDF: uri=$pendingPdfUri, name=$pendingPdfName")
                    }
                }
            }
        }
    }
    
    /**
     * Attempts to get an accessible URI either by:
     * 1. Using persistable URI permission (for ACTION_OPEN_DOCUMENT results)
     * 2. Copying file to cache and using FileProvider (fallback)
     * 
     * NOTE: ACTION_VIEW and ACTION_SEND intents are handled directly in processUri
     * and always copied to cache immediately.
     */
    private suspend fun getAccessibleUri(uri: Uri, intent: Intent, fileName: String): Uri? {
        // Try to take persistable permission (works for ACTION_OPEN_DOCUMENT)
        val permissionTaken = SafUriManager.takePersistablePermission(
            this, 
            uri, 
            intent.flags
        )
        
        if (permissionTaken && canAccessUri(uri)) {
            Log.d(TAG, "Access via persistable permission successful")
            
            // Also add to recent files for later access
            activityScope.launch(Dispatchers.IO) {
                SafUriManager.addRecentFile(applicationContext, uri, intent.flags)
            }
            
            return uri
        }
        
        // If persistable permission failed, copy to cache as fallback
        Log.d(TAG, "Persistable permission not available, copying to cache")
        val cachedUri = copyToCache(uri, fileName)
        if (cachedUri != null) {
            activityScope.launch(Dispatchers.IO) {
                val cleanName = if (fileName.endsWith(".pdf", ignoreCase = true)) fileName else "$fileName.pdf"
                SafUriManager.addRecentFile(applicationContext, cachedUri, intent.flags, customName = cleanName)
            }
        }
        return cachedUri
    }
    
    /**
     * Check if we can read from the given URI.
     */
    private fun canAccessUri(uri: Uri): Boolean {
        return try {
            contentResolver.openInputStream(uri)?.use { 
                // Successfully opened, we have access
                Log.d(TAG, "URI is accessible: $uri")
                true 
            } ?: false
        } catch (e: SecurityException) {
            Log.d(TAG, "SecurityException accessing URI: ${e.message}")
            false
        } catch (e: IOException) {
            Log.d(TAG, "IOException accessing URI: ${e.message}")
            false
        } catch (e: Exception) {
            Log.d(TAG, "Exception accessing URI: ${e.message}")
            false
        }
    }
    
    /**
     * Copy file from content URI to app's cache directory synchronously.
     * Returns a FileProvider URI that can be used within the app.
     * 
     * This MUST be called synchronously in onCreate for ACTION_VIEW/SEND intents
     * because the temporary permission expires when onCreate finishes.
     */
    private suspend fun copyToCacheSynchronous(sourceUri: Uri, fileName: String): Uri? = withContext(Dispatchers.IO) {
        return@withContext try {
            val cacheDir = File(cacheDir, "shared_files")
            if (!cacheDir.exists()) {
                val created = cacheDir.mkdirs()
                Log.d(TAG, "Cache directory created: $created at ${cacheDir.absolutePath}")
            }
            
            // Clean old cached files (older than 1 hour)
            cleanOldCachedFiles(cacheDir)
            
            val extension = getFileExtension(fileName)
            val safeFileName = "shared_${System.currentTimeMillis()}.$extension"
            val targetFile = File(cacheDir, safeFileName)
            
            Log.d(TAG, "Starting copy: $sourceUri -> ${targetFile.absolutePath}")
            
            // Open input stream - this MUST work while we still have permission
            val inputStream = try {
                contentResolver.openInputStream(sourceUri)
            } catch (e: SecurityException) {
                Log.e(TAG, "SecurityException opening input stream: ${e.message}")
                Log.e(TAG, "URI: $sourceUri")
                return@withContext null
            } catch (e: Exception) {
                Log.e(TAG, "Exception opening input stream: ${e.message}", e)
                return@withContext null
            }
            
            if (inputStream == null) {
                Log.e(TAG, "Input stream is null for URI: $sourceUri")
                return@withContext null
            }
            
            // Copy the file
            try {
                var bytesCopied = 0L
                inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        bytesCopied = input.copyTo(output)
                    }
                }
                
                Log.d(TAG, "Copied $bytesCopied bytes to ${targetFile.absolutePath}")
                
                if (targetFile.exists() && targetFile.length() > 0) {
                    // Use FileProvider to create a content URI
                    val resultUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "$packageName.provider",
                        targetFile
                    )
                    Log.d(TAG, "Successfully copied to cache! File size: ${targetFile.length()} bytes")
                    Log.d(TAG, "FileProvider URI: $resultUri")
                    resultUri
                } else {
                    Log.e(TAG, "Copy failed - target file missing or empty. Exists: ${targetFile.exists()}, Size: ${targetFile.length()}")
                    null
                }
            } catch (e: IOException) {
                Log.e(TAG, "IOException during copy: ${e.message}", e)
                // Clean up partial file
                targetFile.delete()
                null
            } catch (e: Exception) {
                Log.e(TAG, "Exception during copy: ${e.message}", e)
                targetFile.delete()
                null
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException in copyToCacheSynchronous: ${e.message}", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception in copyToCacheSynchronous: ${e.message}", e)
            null
        }
    }
    
    /**
     * Legacy method - kept for compatibility but uses the synchronous version
     */
    private suspend fun copyToCache(sourceUri: Uri, fileName: String): Uri? {
        return copyToCacheSynchronous(sourceUri, fileName)
    }
    
    /**
     * Clean cached files older than 1 hour, unless preserved in recent files.
     */
    private fun cleanOldCachedFiles(cacheDir: File) {
        try {
            val oneHourAgo = System.currentTimeMillis() - (60 * 60 * 1000)
            val dao = com.yourname.pdftoolkit.data.local.AppDatabase.getDatabase(applicationContext).recentFilesDao()
            activityScope.launch(Dispatchers.IO) {
                val recentUris = try {
                    dao.getAll().map { it.uriString }
                } catch (e: Exception) {
                    emptyList()
                }
                cacheDir.listFiles()?.forEach { file ->
                    if (file.lastModified() < oneHourAgo) {
                        val isRecent = recentUris.any { it.contains(file.name) }
                        if (!isRecent) {
                            file.delete()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error cleaning cache: ${e.message}")
        }
    }
    
    /**
     * Get file extension from filename.
     */
    private fun getFileExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot >= 0 && lastDot < fileName.length - 1) {
            fileName.substring(lastDot + 1).lowercase()
        } else {
            "pdf"
        }
    }
    
    private fun getParcelableExtraCompat(intent: Intent): Uri? {
        return if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
    
    /**
     * Check if the URI points to a PDF file.
     */
    private fun isPdfUri(uri: Uri, mimeType: String?): Boolean {
        // If mimeType is null, we can't be sure, but check extension
        if (mimeType != null && mimeType == "application/pdf") return true

        return uri.toString().endsWith(".pdf", ignoreCase = true)
    }

    /**
     * Check if the URI points to a Word document.
     */
    private fun isWordUri(uri: Uri, mimeType: String?): Boolean {
        if (mimeType == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
            mimeType == "application/msword"
        ) return true

        val uriString = uri.toString()
        return uriString.endsWith(".docx", ignoreCase = true) ||
            uriString.endsWith(".doc", ignoreCase = true)
    }
    
    /**
     * Get the display name of the file from URI.
     */
    private fun getFileName(uri: Uri): String? {
        var fileName: String? = null
        
        try {
            when (uri.scheme) {
                "content" -> {
                    try {
                        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (nameIndex >= 0) {
                                    fileName = cursor.getString(nameIndex)
                                }
                            }
                        }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "SecurityException querying file name: ${e.message}")
                    }
                }
                "file" -> {
                    fileName = uri.lastPathSegment
                }
            }
        } catch (e: Exception) {
            // Fall back to URI parsing
            Log.w(TAG, "Error parsing file name: ${e.message}")
            fileName = uri.lastPathSegment
        }
        
        return fileName
    }
}
