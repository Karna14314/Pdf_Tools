package com.yourname.pdftoolkit.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.yourname.pdftoolkit.data.FileManager
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream

/**
 * Manages the app's default output folder for saved PDFs and conversions.
 * Creates a "PDF Toolkit" folder in the device's Documents directory.
 */
object OutputFolderManager {
    
    private const val DEFAULT_APP_FOLDER_NAME = "PDF Toolkit"
    private const val KEY_CUSTOM_SUBFOLDER = "custom_export_subfolder"

    fun getExportSubfolderName(context: Context): String {
        val raw = context.getSharedPreferences("pdf_toolkit_settings", Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_SUBFOLDER, DEFAULT_APP_FOLDER_NAME)
            ?.trim()
            .orEmpty()
        return raw.ifBlank { DEFAULT_APP_FOLDER_NAME }
    }

    fun setExportSubfolderName(context: Context, folderName: String) {
        val sanitized = folderName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { DEFAULT_APP_FOLDER_NAME }
        context.getSharedPreferences("pdf_toolkit_settings", Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_SUBFOLDER, sanitized)
            .apply()
    }

    fun getDisplayExportPath(context: Context): String {
        return "Documents/${getExportSubfolderName(context)}"
    }
    
    /**
     * Get or create the app's output folder.
     * On Android 10+, files are saved to public Documents via MediaStore for visibility.
     * On older versions, uses public Documents directory.
     */
    fun getOutputFolder(context: Context): File? {
        val folderName = getExportSubfolderName(context)
        return try {
            // On all versions, use public Documents directory
            // This ensures files are visible in file managers
            @Suppress("DEPRECATION")
            val documentsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val appFolder = File(documentsDir, folderName)
            
            if (!appFolder.exists()) {
                appFolder.mkdirs()
            }
            
            appFolder
        } catch (e: Exception) {
            // Fallback to internal storage only if public storage fails
            File(context.filesDir, folderName).also {
                if (!it.exists()) it.mkdirs()
            }
        }
    }
    
    /**
     * Create an output file in the app's folder.
     * Returns the file and a content URI for sharing.
     */
    fun createOutputFile(
        context: Context,
        fileName: String,
        mimeType: String = "application/pdf"
    ): OutputFile? {
        return try {
            val folder = getOutputFolder(context) ?: return null
            
            // Ensure unique filename
            val uniqueFileName = generateUniqueFileName(folder, fileName)
            val file = File(folder, uniqueFileName)
            
            // Create the file
            file.createNewFile()
            
            // Get content URI via FileProvider
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
            
            OutputFile(file, contentUri, uniqueFileName)
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Create an output stream for writing to a file in the app's folder.
     * Notifies MediaStore only after the stream is flushed and closed so files
     * are never indexed with 0 bytes.
     */
    fun createOutputStream(
        context: Context,
        fileName: String
    ): OutputStreamResult? {
        return try {
            val outputFile = createOutputFile(context, fileName) ?: return null
            val appContext = context.applicationContext
            val rawStream = FileOutputStream(outputFile.file)
            val wrappedStream = object : FilterOutputStream(rawStream) {
                private var closed = false
                override fun write(b: ByteArray, off: Int, len: Int) {
                    out.write(b, off, len)
                }
                override fun close() {
                    if (closed) return
                    closed = true
                    try {
                        out.flush()
                    } finally {
                        super.close()
                        if (outputFile.file.exists() && outputFile.file.length() > 0L) {
                            notifyMediaStore(appContext, outputFile.file)
                        }
                    }
                }
            }
            
            OutputStreamResult(
                outputStream = wrappedStream,
                outputFile = outputFile
            )
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Save content to Media Store (for better visibility in file managers).
     * Used on Android 10+ for public documents.
     */
    fun saveToMediaStore(
        context: Context,
        fileName: String,
        mimeType: String,
        content: ByteArray
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null
        }
        
        return try {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/${getExportSubfolderName(context)}")
            }
            
            val uri = context.contentResolver.insert(
                MediaStore.Files.getContentUri("external"),
                contentValues
            )
            
            uri?.let {
                context.contentResolver.openOutputStream(it)?.use { outputStream ->
                    outputStream.write(content)
                }
            }
            
            uri
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Publish an already-rendered file (e.g. from cache) into the public
     * Documents/PDF Toolkit folder via MediaStore.
     * Works under scoped storage (Android 10+) with no storage permission.
     * Returns the MediaStore content URI and final display name, or null.
     */
    fun publishFileToPublicFolder(
        context: Context,
        source: File,
        fileName: String,
        mimeType: String = "application/pdf"
    ): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!source.exists()) return null
        return try {
            val resolver = context.contentResolver
            val uniqueName = findUniqueMediaDisplayName(resolver, fileName)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOCUMENTS}/${getExportSubfolderName(context)}"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Files.getContentUri("external")
            val uri = resolver.insert(collection, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: throw java.io.IOException("Cannot open output stream")
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                uri to uniqueName
            } catch (e: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) { }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun findUniqueMediaDisplayName(
        resolver: android.content.ContentResolver,
        fileName: String
    ): String {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "pdf")
        var candidate = fileName
        var counter = 1
        while (counter < 1000) {
            val exists = try {
                resolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                    arrayOf(candidate),
                    null
                )?.use { it.count > 0 } ?: false
            } catch (_: Exception) {
                false
            }
            if (!exists) return candidate
            candidate = "${base}_$counter.$ext"
            counter++
        }
        return "${base}_${System.currentTimeMillis()}.$ext"
    }

    /**
     * Get the path to the app's output folder for display.
     */
    fun getOutputFolderPath(context: Context): String {
        val subfolder = getExportSubfolderName(context)
        return try {
            val folder = getOutputFolder(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "Documents/$subfolder"
            } else {
                folder?.absolutePath ?: "Documents/$subfolder"
            }
        } catch (e: Exception) {
            "Documents/$subfolder"
        }
    }
    
    /**
     * List all files in the output folder.
     */
    fun listOutputFiles(context: Context): List<OutputFileInfo> {
        return try {
            val folder = getOutputFolder(context) ?: return emptyList()
            
            folder.listFiles()
                ?.filter { it.isFile }
                ?.sortedByDescending { it.lastModified() }
                ?.map { file ->
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.provider",
                        file
                    )
                    OutputFileInfo(
                        file = file,
                        uri = uri,
                        name = file.name,
                        size = file.length(),
                        formattedSize = FileManager.formatFileSize(file.length()),
                        lastModified = file.lastModified()
                    )
                } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
    
    /**
     * Delete a file from the output folder.
     */
    fun deleteOutputFile(file: File): Boolean {
        return try {
            file.delete()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Rename an output file in the app's output folder and return its new FileProvider URI & display name.
     */
    fun renameOutputFile(
        context: Context,
        oldFile: File,
        desiredName: String
    ): OutputFile? {
        return try {
            if (!oldFile.exists()) return null
            val folder = oldFile.parentFile ?: return null
            val sanitized = desiredName.trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
            if (sanitized.isBlank() || sanitized == ".pdf") return null
            val uniqueName = if (sanitized == oldFile.name) sanitized else generateUniqueFileName(folder, sanitized)
            val newFile = File(folder, uniqueName)
            if (oldFile.renameTo(newFile)) {
                notifyMediaStore(context, newFile)
                val contentUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.provider",
                    newFile
                )
                OutputFile(newFile, contentUri, uniqueName)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Rename an output file by its FileProvider content URI inside the app's output folder.
     */
    fun renameOutputUri(
        context: Context,
        uri: Uri,
        desiredName: String
    ): OutputFile? {
        return try {
            val folder = getOutputFolder(context) ?: return null
            val currentName = uri.lastPathSegment ?: return null
            val oldFile = File(folder, currentName)
            renameOutputFile(context, oldFile, desiredName)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Get total size of all files in output folder.
     */
    fun getOutputFolderSize(context: Context): Long {
        return try {
            val folder = getOutputFolder(context) ?: return 0L
            folder.listFiles()?.sumOf { it.length() } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }
    
    /**
     * Clear all files in output folder.
     */
    fun clearOutputFolder(context: Context): Boolean {
        return try {
            val folder = getOutputFolder(context) ?: return false
            folder.listFiles()?.forEach { it.delete() }
            true
        } catch (e: Exception) {
            false
        }
    }
    
    private fun generateUniqueFileName(folder: File, originalName: String): String {
        val baseName = originalName.substringBeforeLast('.')
        val extension = originalName.substringAfterLast('.', "pdf")
        
        var fileName = originalName
        var counter = 1
        
        while (File(folder, fileName).exists()) {
            fileName = "${baseName}_$counter.$extension"
            counter++
        }
        
        return fileName
    }
    
    /**
     * Notify MediaStore about a new file so it appears in file managers.
     * On Android 10+, we need to scan the file properly.
     */
    private fun notifyMediaStore(context: Context, file: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // On Android 10+, scan the file using MediaScannerConnection
                // This is more reliable than trying to insert into MediaStore
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("application/pdf"),
                    null
                )
                
                // Also try to make the parent folder visible
                val parentFolder = file.parentFile
                if (parentFolder != null && parentFolder.exists()) {
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        arrayOf(parentFolder.absolutePath),
                        null,
                        null
                    )
                }
            } else {
                // On older versions, use MediaScannerConnection
                @Suppress("DEPRECATION")
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("application/pdf"),
                    null
                )
            }
        } catch (e: Exception) {
            // Silently fail - file is still created, just might not be immediately visible
            android.util.Log.e("OutputFolderManager", "Failed to notify MediaStore", e)
        }
    }
}

/**
 * Represents an output file with its file reference and content URI.
 */
data class OutputFile(
    val file: File,
    val contentUri: Uri,
    val fileName: String
)

/**
 * Result when creating an output stream.
 */
data class OutputStreamResult(
    val outputStream: OutputStream,
    val outputFile: OutputFile
)

/**
 * Information about a file in the output folder.
 */
data class OutputFileInfo(
    val file: File,
    val uri: Uri,
    val name: String,
    val size: Long,
    val formattedSize: String,
    val lastModified: Long
)
