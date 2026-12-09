package com.yourname.pdftoolkit.ui.screens
import com.yourname.pdftoolkit.util.safeLaunch

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yourname.pdftoolkit.BuildConfig
import com.yourname.pdftoolkit.R
import com.yourname.pdftoolkit.data.SafUriManager
import com.yourname.pdftoolkit.ui.navigation.Screen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Tool section enumeration for categorization.
 */
@Composable
fun getToolSections(): List<ToolSectionData> {
    return listOf(
        ToolSectionData(stringResource(R.string.category_quick_actions)),
        ToolSectionData(stringResource(R.string.category_organize)),
        ToolSectionData(stringResource(R.string.category_convert)),
        ToolSectionData(stringResource(R.string.category_security)),
        ToolSectionData(stringResource(R.string.category_image_tools)),
        ToolSectionData(stringResource(R.string.category_view_export))
    )
}

data class ToolSectionData(val title: String)

/**
 * Favorite tool ids persisted in SharedPreferences as a string set.
 */
private const val FAVORITE_TOOLS_PREFS = "favorite_tools_prefs"
private const val FAVORITE_TOOLS_KEY = "favorite_tool_ids"

private fun loadFavoriteToolIds(context: android.content.Context): Set<String> {
    return context.getSharedPreferences(FAVORITE_TOOLS_PREFS, android.content.Context.MODE_PRIVATE)
        .getStringSet(FAVORITE_TOOLS_KEY, emptySet())
        .orEmpty()
}

private fun saveFavoriteToolIds(context: android.content.Context, ids: Set<String>) {
    context.getSharedPreferences(FAVORITE_TOOLS_PREFS, android.content.Context.MODE_PRIVATE)
        .edit()
        .putStringSet(FAVORITE_TOOLS_KEY, ids)
        .apply()
}

// Keep for backwards compatibility
enum class ToolSection(val title: String) {
    QUICK_ACTIONS("Quick Actions"),
    ORGANIZE("Organize"),
    CONVERT("Convert"),
    SECURITY("Security"),
    IMAGE_TOOLS("Image Tools"),
    VIEW_EXPORT("View & Export")
}

/**
 * Data class representing a PDF/Image tool.
 */
data class ToolItem(
    val id: String,
    val titleResId: Int,
    val descResId: Int,
    val icon: ImageVector,
    val section: ToolSection,
    val screen: Screen
) {
    @Composable
    fun getTitle(): String = stringResource(titleResId)
    
    @Composable
    fun getDescription(): String = stringResource(descResId)
}

/**
 * Tools Screen - Primary home screen with sectioned layout.
 * Organized in grid/card-based design with clear categorization.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(
    onNavigateToScreen: (Screen) -> Unit,
    onNavigateToRoute: ((String) -> Unit)? = null,
    onOpenPdfViewer: (Uri, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    /**
     * Copy content URI to app cache for reliable access.
     * This is critical for picker URIs that lose permission quickly.
     */
    suspend fun copyUriToCache(context: android.content.Context, uri: Uri): Uri? = withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val cacheDir = File(context.cacheDir, "viewer_cache")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            
            val tempFile = File(cacheDir, "pdf_${System.currentTimeMillis()}.pdf")
            
            // Try to copy the file
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null
            
            // Return file:// URI for direct file access
            Uri.fromFile(tempFile)
        } catch (e: Exception) {
            android.util.Log.e("ToolsScreen", "Failed to copy URI to cache", e)
            null
        }
    }
    
    /**
     * PDF picker using SAF (ACTION_OPEN_DOCUMENT).
     * Immediately copies picked file to cache before opening to avoid permission issues.
     */
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { selectedUri ->
            scope.launch {
                // Take persistable URI permission immediately
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                val persistedFile = SafUriManager.addRecentFile(context, selectedUri, flags)
                
                val name = persistedFile?.name?.substringBeforeLast('.') ?: run {
                    var displayName = "PDF Document"
                    context.contentResolver.query(selectedUri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIndex >= 0) {
                                displayName = c.getString(nameIndex)?.substringBeforeLast('.') ?: displayName
                            }
                        }
                    }
                    displayName
                }
                
                // CRITICAL: Copy to cache before opening to avoid permission expiration
                val cachedUri = copyUriToCache(context, selectedUri)
                if (cachedUri != null) {
                    onOpenPdfViewer(cachedUri, name)
                } else {
                    // Fallback to direct URI if copy fails
                    onOpenPdfViewer(selectedUri, name)
                }
            }
        }
    }
    
    val allTools = getAllTools()

    var searchQuery by remember { mutableStateOf("") }
    var favoriteIds by remember { mutableStateOf(loadFavoriteToolIds(context)) }
    var showFavoritePicker by remember { mutableStateOf(false) }

    fun toggleFavorite(tool: ToolItem) {
        val updated = if (favoriteIds.contains(tool.id)) {
            favoriteIds - tool.id
        } else {
            favoriteIds + tool.id
        }
        favoriteIds = updated
        saveFavoriteToolIds(context, updated)
    }

    fun handleToolClick(tool: ToolItem) {
        if (tool.screen == Screen.Home && tool.id == "view_pdf") {
            // Special handling for View PDF
            pdfPickerLauncher.safeLaunch(arrayOf("application/pdf"), context)
        } else {
            // Check if this is an image tool that needs special routing
            val imageToolIds = listOf("image_compress", "image_resize", "image_convert", "image_metadata")
            if (imageToolIds.contains(tool.id) && onNavigateToRoute != null) {
                // Use route with operation parameter for image tools
                val route = Screen.getRouteForToolId(tool.id)
                onNavigateToRoute(route)
            } else {
                // Use screen object for other tools
                onNavigateToScreen(tool.screen)
            }
        }
    }

    val trimmedQuery = searchQuery.trim()
    // Derived so typing only recomputes the filtered lists instead of
    // re-running string lookups for every card on each keystroke.
    val searchResults by remember(trimmedQuery) {
        derivedStateOf {
            if (trimmedQuery.isEmpty()) {
                emptyList()
            } else {
                allTools.filter { tool ->
                    context.getString(tool.titleResId).contains(trimmedQuery, ignoreCase = true) ||
                        context.getString(tool.descResId).contains(trimmedQuery, ignoreCase = true)
                }
            }
        }
    }
    val favoriteTools by remember(allTools, favoriteIds) {
        derivedStateOf { allTools.filter { favoriteIds.contains(it.id) } }
    }

    var isListView by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        isListView = com.yourname.pdftoolkit.util.ToolSettingsStore.loadBoolean(context, "tools_ui", "is_list_view") ?: false
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        // Subtitle
        item {
            Text(
                text = stringResource(R.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Search + View Toggle
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.tools_search_hint)) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = {
                        val next = !isListView
                        isListView = next
                        scope.launch {
                            com.yourname.pdftoolkit.util.ToolSettingsStore.saveBoolean(context, "tools_ui", "is_list_view", next)
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isListView) Icons.Default.GridView else Icons.Default.ViewList,
                        contentDescription = if (isListView) "Switch to Grid View" else "Switch to List View"
                    )
                }
            }
        }

        if (trimmedQuery.isNotEmpty()) {
            // Search results replace sections while searching
            item {
                SectionHeader(title = stringResource(R.string.tools_search_results))
            }

            if (searchResults.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.tools_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                item {
                    ToolGrid(
                        tools = searchResults,
                        isListView = isListView,
                        onToolClick = ::handleToolClick
                    )
                }
            }
        } else {
            // Favorites header with add button (grid auto-hidden when none)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.tools_favorites),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showFavoritePicker = true }) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = stringResource(R.string.tools_add_favorite)
                        )
                    }
                }
            }

            if (favoriteTools.isNotEmpty()) {
                item {
                    ToolGrid(
                        tools = favoriteTools,
                        isListView = isListView,
                        onToolClick = ::handleToolClick
                    )
                }
            }

            // Sections
            ToolSection.entries.forEach { section ->
                val sectionTools = allTools.filter { it.section == section }
                if (sectionTools.isNotEmpty()) {
                    item {
                        SectionHeader(title = getSectionTitle(section))
                    }

                    item {
                        ToolGrid(
                            tools = sectionTools,
                            isListView = isListView,
                            onToolClick = ::handleToolClick
                        )
                    }
                }
            }
        }

        // Bottom spacing
        item {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    if (showFavoritePicker) {
        FavoritePickerDialog(
            allTools = allTools,
            favoriteIds = favoriteIds,
            onToggleFavorite = ::toggleFavorite,
            onDismiss = { showFavoritePicker = false }
        )
    }
}

/**
 * Get localized title for a ToolSection.
 */
@Composable
private fun getSectionTitle(section: ToolSection): String {
    return when (section) {
        ToolSection.QUICK_ACTIONS -> stringResource(R.string.category_quick_actions)
        ToolSection.ORGANIZE -> stringResource(R.string.category_organize)
        ToolSection.CONVERT -> stringResource(R.string.category_convert)
        ToolSection.SECURITY -> stringResource(R.string.category_security)
        ToolSection.IMAGE_TOOLS -> stringResource(R.string.category_image_tools)
        ToolSection.VIEW_EXPORT -> stringResource(R.string.category_view_export)
    }
}

@Composable
private fun SectionHeader(title: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(8.dp))
        Divider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolGrid(
    tools: List<ToolItem>,
    isListView: Boolean = false,
    onToolClick: (ToolItem) -> Unit
) {
    if (isListView) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tools.forEach { tool ->
                Card(
                    onClick = { onToolClick(tool) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.getTitle(),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(24.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tool.getTitle(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = tool.getDescription(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        return
    }
    // Use a 3-column grid for compact display
    val rows = tools.chunked(3)

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        rows.forEachIndexed { rowIndex, rowTools ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowTools.forEach { tool ->
                    ToolCard(
                        tool = tool,
                        onClick = { onToolClick(tool) },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Fill remaining space if row is incomplete
                repeat(3 - rowTools.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * Picker dialog for choosing favorite tools. The tool grid itself stays
 * untouched; all favorite management happens here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritePickerDialog(
    allTools: List<ToolItem>,
    favoriteIds: Set<String>,
    onToggleFavorite: (ToolItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools_favorites)) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Group rows by section for quick scanning
                ToolSection.entries.forEach { section ->
                    val sectionTools = allTools.filter { it.section == section }
                    if (sectionTools.isNotEmpty()) {
                        item(key = "header_${section.name}") {
                            Text(
                                text = getSectionTitle(section),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                            )
                        }
                        items(
                            items = sectionTools,
                            key = { it.id }
                        ) { tool ->
                            val checked = favoriteIds.contains(tool.id)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleFavorite(tool) }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = tool.getTitle(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolCard(
    tool: ToolItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isVisible by remember { mutableStateOf(false) }
    
    LaunchedEffect(Unit) {
        isVisible = true
    }
    
    val scale by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0.9f,
        animationSpec = tween(durationMillis = 200),
        label = "tool_card_scale"
    )
    
    Card(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .aspectRatio(1f),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = tool.getTitle(),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = tool.getTitle(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

/**
 * Get all tools organized by section.
 * Total: 25+ tools
 */
@Composable
fun getAllTools(): List<ToolItem> = listOf(
    // SECTION 1: QUICK ACTIONS (Top, Always Visible)
    ToolItem(
        id = "merge",
        titleResId = R.string.tool_merge_pdf,
        descResId = R.string.desc_merge_pdfs,
        icon = Icons.Default.MergeType,
        section = ToolSection.QUICK_ACTIONS,
        screen = Screen.Merge
    ),
    ToolItem(
        id = "split",
        titleResId = R.string.tool_split_pdf,
        descResId = R.string.desc_split_pdf,
        icon = Icons.Default.CallSplit,
        section = ToolSection.QUICK_ACTIONS,
        screen = Screen.Split
    ),
    ToolItem(
        id = "compress",
        titleResId = R.string.tool_compress_pdf,
        descResId = R.string.desc_compress_pdf,
        icon = Icons.Default.Compress,
        section = ToolSection.QUICK_ACTIONS,
        screen = Screen.Compress
    ),
    ToolItem(
        id = "pdf_to_image",
        titleResId = R.string.tool_pdf_to_images,
        descResId = R.string.desc_pdf_to_images,
        icon = Icons.Default.PhotoLibrary,
        section = ToolSection.QUICK_ACTIONS,
        screen = Screen.PdfToImage
    ),
    ToolItem(
        id = "image_to_pdf",
        titleResId = R.string.tool_images_to_pdf,
        descResId = R.string.desc_images_to_pdf,
        icon = Icons.Default.Image,
        section = ToolSection.QUICK_ACTIONS,
        screen = Screen.Convert
    ),
    
    // SECTION 2: ORGANIZE
    ToolItem(
        id = "reorder",
        titleResId = R.string.tool_reorder_pages,
        descResId = R.string.desc_reorder_pages,
        icon = Icons.Default.SwapVert,
        section = ToolSection.ORGANIZE,
        screen = Screen.Reorder
    ),
    ToolItem(
        id = "rotate",
        titleResId = R.string.tool_rotate_pages,
        descResId = R.string.desc_rotate_pages,
        icon = Icons.Default.RotateRight,
        section = ToolSection.ORGANIZE,
        screen = Screen.Rotate
    ),
    ToolItem(
        id = "delete_pages",
        titleResId = R.string.tool_delete_pages,
        descResId = R.string.desc_delete_pages,
        icon = Icons.Default.Delete,
        section = ToolSection.ORGANIZE,
        screen = Screen.Organize
    ),
    ToolItem(
        id = "extract",
        titleResId = R.string.tool_extract_pages,
        descResId = R.string.desc_extract_pages,
        icon = Icons.Default.ContentCopy,
        section = ToolSection.ORGANIZE,
        screen = Screen.Extract
    ),
    ToolItem(
        id = "crop_pdf",
        titleResId = R.string.tool_crop_pdf,
        descResId = R.string.desc_crop_pdf,
        icon = Icons.Default.Crop,
        section = ToolSection.ORGANIZE,
        screen = Screen.CropPdf
    ),
    ToolItem(
        id = "print_studio",
        titleResId = R.string.tool_print_studio,
        descResId = R.string.desc_print_studio,
        icon = Icons.Default.Print,
        section = ToolSection.ORGANIZE,
        screen = Screen.PrintStudio
    ),
    
    // SECTION 3: CONVERT (PDF-CENTRIC)
    ToolItem(
        id = "html_to_pdf",
        titleResId = R.string.tool_html_to_pdf,
        descResId = R.string.desc_html_to_pdf,
        icon = Icons.Default.Language,
        section = ToolSection.CONVERT,
        screen = Screen.HtmlToPdf
    ),
    ToolItem(
        id = "scan_to_pdf",
        titleResId = R.string.tool_scan_to_pdf,
        descResId = R.string.desc_scan_to_pdf,
        icon = Icons.Default.CameraAlt,
        section = ToolSection.CONVERT,
        screen = Screen.ScanToPdf
    ),
    ToolItem(
        id = "doc_to_pdf",
        titleResId = R.string.tool_doc_to_pdf,
        descResId = R.string.desc_doc_to_pdf,
        icon = Icons.Default.Description,
        section = ToolSection.CONVERT,
        screen = Screen.DocToPdf
    ),
    ToolItem(
        id = "ocr",
        titleResId = R.string.tool_ocr,
        descResId = R.string.desc_ocr,
        icon = Icons.Default.DocumentScanner,
        section = ToolSection.CONVERT,
        screen = Screen.Ocr
    ),
    ToolItem(
        id = "extract_text",
        titleResId = R.string.tool_extract_text,
        descResId = R.string.desc_extract_text,
        icon = Icons.Default.TextFields,
        section = ToolSection.CONVERT,
        screen = Screen.ExtractText
    ),
    
    // SECTION 4: SECURITY
    ToolItem(
        id = "lock",
        titleResId = R.string.tool_lock_pdf,
        descResId = R.string.desc_lock_pdf,
        icon = Icons.Default.Lock,
        section = ToolSection.SECURITY,
        screen = Screen.Security
    ),
    ToolItem(
        id = "unlock",
        titleResId = R.string.tool_unlock_pdf,
        descResId = R.string.desc_unlock_pdf,
        icon = Icons.Default.LockOpen,
        section = ToolSection.SECURITY,
        screen = Screen.Unlock
    ),
    ToolItem(
        id = "watermark",
        titleResId = R.string.tool_add_watermark,
        descResId = R.string.desc_add_watermark,
        icon = Icons.Default.WaterDrop,
        section = ToolSection.SECURITY,
        screen = Screen.Watermark
    ),
    ToolItem(
        id = "sign",
        titleResId = R.string.tool_sign_pdf,
        descResId = R.string.desc_sign,
        icon = Icons.Default.Draw,
        section = ToolSection.SECURITY,
        screen = Screen.SignPdf
    ),
    ToolItem(
        id = "fill_forms",
        titleResId = R.string.tool_fill_forms,
        descResId = R.string.desc_fill_forms,
        icon = Icons.Default.EditNote,
        section = ToolSection.SECURITY,
        screen = Screen.FillForms
    ),
    ToolItem(
        id = "flatten",
        titleResId = R.string.tool_flatten_pdf,
        descResId = R.string.desc_flatten_pdf,
        icon = Icons.Default.Layers,
        section = ToolSection.SECURITY,
        screen = Screen.Flatten
    ),
    ToolItem(
        id = "invert_pdf",
        titleResId = R.string.tool_invert_pdf,
        descResId = R.string.desc_invert_pdf,
        icon = Icons.Default.InvertColors,
        section = ToolSection.CONVERT,
        screen = Screen.InvertPdf
    ),
    
    // SECTION 5: IMAGE TOOLS (LOW-BLOAT ONLY)
    ToolItem(
        id = "image_compress",
        titleResId = R.string.tool_image_compress,
        descResId = R.string.desc_compress_image,
        icon = Icons.Default.Compress,
        section = ToolSection.IMAGE_TOOLS,
        screen = Screen.ImageTools
    ),
    ToolItem(
        id = "image_resize",
        titleResId = R.string.tool_image_resize,
        descResId = R.string.desc_resize_image,
        icon = Icons.Default.AspectRatio,
        section = ToolSection.IMAGE_TOOLS,
        screen = Screen.ImageTools
    ),
    ToolItem(
        id = "image_convert",
        titleResId = R.string.tool_image_convert,
        descResId = R.string.desc_convert_format,
        icon = Icons.Default.Transform,
        section = ToolSection.IMAGE_TOOLS,
        screen = Screen.ImageTools
    ),
    ToolItem(
        id = "image_metadata",
        titleResId = R.string.tool_image_metadata,
        descResId = R.string.desc_strip_metadata,
        icon = Icons.Default.DeleteSweep,
        section = ToolSection.IMAGE_TOOLS,
        screen = Screen.ImageTools
    ),
    
    // SECTION 6: VIEW & EXPORT
    ToolItem(
        id = "view_pdf",
        titleResId = R.string.tool_view_pdf,
        descResId = R.string.desc_view_pdf,
        icon = Icons.Default.PictureAsPdf,
        section = ToolSection.VIEW_EXPORT,
        screen = Screen.Home // Special handling
    ),
    ToolItem(
        id = "page_numbers",
        titleResId = R.string.tool_page_numbers,
        descResId = R.string.desc_page_numbers,
        icon = Icons.Default.FormatListNumbered,
        section = ToolSection.VIEW_EXPORT,
        screen = Screen.PageNumber
    ),
    ToolItem(
        id = "metadata",
        titleResId = R.string.tool_view_metadata,
        descResId = R.string.desc_view_metadata,
        icon = Icons.Default.Info,
        section = ToolSection.VIEW_EXPORT,
        screen = Screen.Metadata
    )
)
