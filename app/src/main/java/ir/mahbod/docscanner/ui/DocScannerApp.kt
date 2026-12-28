package ir.mahbod.docscanner.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import ir.mahbod.docscanner.data.AccentColor
import ir.mahbod.docscanner.data.AppSettings
import ir.mahbod.docscanner.data.DocumentRepository
import ir.mahbod.docscanner.data.ScanQuality
import ir.mahbod.docscanner.data.ThemeMode
import ir.mahbod.docscanner.model.ScanFilter
import ir.mahbod.docscanner.model.ScannedDocument
import ir.mahbod.docscanner.util.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DocScannerApp(
    settings: AppSettings,
    currentThemeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    currentAccentColor: AccentColor,
    onAccentColorChange: (AccentColor) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val repo = remember { DocumentRepository(context) }
    val scope = rememberCoroutineScope()

    var documents by remember { mutableStateOf(repo.loadDocuments()) }
    var selectedDoc by remember { mutableStateOf<ScannedDocument?>(null) }
    var selectedDocIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var appendTargetDocId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var renameDoc by remember { mutableStateOf<ScannedDocument?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showBatchScanner by remember { mutableStateOf(false) }
    var batchIsAutoMode by remember { mutableStateOf(true) }
    var showBatchModeDialog by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }

    var currentQuality by remember { mutableStateOf(settings.getQuality()) }
    var batchInterval by remember { mutableIntStateOf(settings.getBatchIntervalSeconds()) }
    var saveTreeUri by remember { mutableStateOf(settings.getSaveTreeUri()) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            settings.setSaveTreeUri(uri)
            saveTreeUri = uri
            Toast.makeText(context, "Save location updated", Toast.LENGTH_SHORT).show()
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isProcessing = true
                val result = withContext(Dispatchers.IO) { repo.exportBackup(uri) }
                isProcessing = false
                val msg = if (result.success) {
                    "Backup saved (${result.docCount} document${if (result.docCount == 1) "" else "s"})"
                } else {
                    result.error ?: "Backup failed"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isProcessing = true
                val result = withContext(Dispatchers.IO) { repo.importBackup(uri) }
                if (result.success) {
                    documents = withContext(Dispatchers.IO) { repo.loadDocuments() }
                }
                isProcessing = false
                val msg = if (result.success) {
                    val skippedNote = if (result.skippedCount > 0) " (${result.skippedCount} already existed)" else ""
                    "Restored ${result.restoredCount} document${if (result.restoredCount == 1) "" else "s"}$skippedNote"
                } else {
                    result.error ?: "Restore failed"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val scannerOptions = remember {
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    }
    val scanner = remember { GmsDocumentScanning.getClient(scannerOptions) }

    fun handleScannedUris(uris: List<Uri>, autoCrop: Boolean = false) {
        if (uris.isEmpty()) return
        scope.launch {
            isProcessing = true
            val targetId = appendTargetDocId
            val updatedDoc = withContext(Dispatchers.IO) {
                if (targetId != null) {
                    repo.appendPagesToDocument(targetId, uris, currentQuality)
                } else {
                    repo.createDocumentFromUris(uris, currentQuality, autoCrop)
                }
            }
            documents = withContext(Dispatchers.IO) { repo.loadDocuments() }
            if (updatedDoc != null) {
                selectedDoc = updatedDoc
            }
            appendTargetDocId = null
            isProcessing = false
        }
    }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val uris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            handleScannedUris(uris)
        } else {
            appendTargetDocId = null
        }
    }

    fun launchScanner(forAppendDocId: String? = null) {
        if (activity == null) return
        appendTargetDocId = forAppendDocId
        scanner.getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener { e ->
                appendTargetDocId = null
                Toast.makeText(context, "Scanner error: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    fun sharePdf(doc: ScannedDocument) {
        scope.launch {
            isProcessing = true
            val file = withContext(Dispatchers.IO) { PdfExporter.exportToCache(context, doc) }
            isProcessing = false
            if (file != null) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, doc.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share PDF"))
            } else {
                Toast.makeText(context, "Failed to create PDF", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun shareMultiplePdfs(docs: List<ScannedDocument>) {
        if (docs.isEmpty()) return
        if (docs.size == 1) {
            sharePdf(docs.first())
            return
        }
        scope.launch {
            isProcessing = true
            val uris = withContext(Dispatchers.IO) {
                val list = ArrayList<Uri>()
                val usedNames = mutableMapOf<String, Int>()
                docs.forEach { doc ->
                    val count = (usedNames[doc.name] ?: 0) + 1
                    usedNames[doc.name] = count
                    val suffix = if (count > 1) "_$count" else ""
                    val file = PdfExporter.exportToCache(context, doc, suffix)
                    if (file != null) {
                        list.add(
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                        )
                    }
                }
                list
            }
            isProcessing = false
            if (uris.isNotEmpty()) {
                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "application/pdf"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share ${uris.size} PDFs"))
            } else {
                Toast.makeText(context, "Failed to create PDFs", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun sharePageImage(pagePath: String, title: String) {
        val srcFile = File(pagePath)
        if (!srcFile.exists()) return
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val shareFile = File(exportDir, "page_${System.currentTimeMillis()}.jpg")
        srcFile.copyTo(shareFile, overwrite = true)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            shareFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Image"))
    }

    fun exportPdfToLocation(doc: ScannedDocument) {
        scope.launch {
            isProcessing = true
            val uri = withContext(Dispatchers.IO) {
                PdfExporter.saveToLocation(context, doc, saveTreeUri)
            }
            isProcessing = false
            val msg = if (uri != null) {
                if (saveTreeUri != null) "Saved ${doc.name}.pdf to selected folder"
                else "Saved to Downloads/DocScanner/${doc.name}.pdf"
            } else {
                "Failed to export PDF"
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    // System back button handling: never exit app when inside editor, batch scanner, or multi-select
    BackHandler(enabled = showBatchScanner) {
        showBatchScanner = false
    }
    BackHandler(enabled = !showBatchScanner && selectedDoc != null) {
        selectedDoc = null
    }
    BackHandler(enabled = !showBatchScanner && selectedDoc == null && selectedDocIds.isNotEmpty()) {
        selectedDocIds = emptySet()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showBatchScanner) {
            BatchScannerScreen(
                isAutoMode = batchIsAutoMode,
                intervalSeconds = batchInterval,
                onDone = { items ->
                    showBatchScanner = false
                    if (items.isNotEmpty()) {
                        scope.launch {
                            isProcessing = true
                            val updatedDoc = withContext(Dispatchers.IO) {
                                repo.createDocumentFromBatch(items, currentQuality)
                            }
                            documents = withContext(Dispatchers.IO) { repo.loadDocuments() }
                            if (updatedDoc != null) {
                                selectedDoc = updatedDoc
                            }
                            isProcessing = false
                        }
                    }
                },
                onCancel = { showBatchScanner = false }
            )
        } else {
            val activeDoc = selectedDoc
            if (activeDoc == null) {
                val visibleDocs = documents.filter {
                    searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true)
                }
                HomeScreen(
                    documents = visibleDocs,
                    selectedDocIds = selectedDocIds,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    onScanClick = { launchScanner(null) },
                    onBatchClick = {
                        appendTargetDocId = null
                        showBatchModeDialog = true
                    },
                    onSettingsClick = { showSettings = true },
                    onOpenDoc = { selectedDoc = it },
                    onToggleSelect = { docId ->
                        selectedDocIds = if (docId in selectedDocIds) {
                            selectedDocIds - docId
                        } else {
                            selectedDocIds + docId
                        }
                    },
                    onSelectAll = {
                        val allIds = visibleDocs.map { it.id }.toSet()
                        selectedDocIds = if (selectedDocIds.size == allIds.size && allIds.isNotEmpty()) {
                            emptySet()
                        } else {
                            allIds
                        }
                    },
                    onClearSelection = { selectedDocIds = emptySet() },
                    onShareSelected = {
                        val targetDocs = documents.filter { it.id in selectedDocIds }
                        selectedDocIds = emptySet()
                        shareMultiplePdfs(targetDocs)
                    },
                    onDeleteSelected = { showBulkDeleteDialog = true },
                    onRenameDoc = { renameDoc = it },
                    onExportPdf = { exportPdfToLocation(it) },
                    onSharePdf = { sharePdf(it) },
                    onDeleteDoc = { doc ->
                        scope.launch {
                            documents = withContext(Dispatchers.IO) { repo.deleteDocument(doc.id) }
                        }
                    }
                )
            } else {
                DocumentEditorScreen(
                    document = activeDoc,
                    onBack = { selectedDoc = null },
                    onRenameClick = { renameDoc = activeDoc },
                    onAddPageClick = { launchScanner(activeDoc.id) },
                    onExportPdf = { exportPdfToLocation(activeDoc) },
                    onSharePdf = { sharePdf(activeDoc) },
                    onShareImage = { pagePath -> sharePageImage(pagePath, activeDoc.name) },
                    onApplyFilterAndRotate = { pageId, filter, rotation ->
                        scope.launch {
                            isProcessing = true
                            val updated = withContext(Dispatchers.IO) {
                                repo.updatePageFilterAndRotation(
                                    activeDoc.id,
                                    pageId,
                                    filter,
                                    rotation,
                                    currentQuality
                                )
                            }
                            if (updated != null) {
                                selectedDoc = updated
                                documents = withContext(Dispatchers.IO) { repo.loadDocuments() }
                            }
                            isProcessing = false
                        }
                    }
                )
            }
        }

        if (isProcessing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color.White)
            }
        }
    }

    renameDoc?.let { target ->
        RenameDialog(
            currentName = target.name,
            onDismiss = { renameDoc = null },
            onConfirm = { newName ->
                renameDoc = null
                scope.launch {
                    documents = withContext(Dispatchers.IO) { repo.renameDocument(target.id, newName) }
                    if (selectedDoc?.id == target.id) {
                        selectedDoc = documents.find { it.id == target.id }
                    }
                }
            }
        )
    }

    if (showBatchModeDialog) {
        AlertDialog(
            onDismissRequest = { showBatchModeDialog = false },
            title = { Text("Choose Batch Mode", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showBatchModeDialog = false
                            batchIsAutoMode = true
                            showBatchScanner = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Auto Batch (Timer every ${batchInterval}s)")
                    }
                    OutlinedButton(
                        onClick = {
                            showBatchModeDialog = false
                            batchIsAutoMode = false
                            showBatchScanner = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Manual Batch (Shutter button)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchModeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBulkDeleteDialog) {
        val count = selectedDocIds.size
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Delete $count document${if (count == 1) "" else "s"}?") },
            text = { Text("Selected documents will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val idsToDelete = selectedDocIds
                        showBulkDeleteDialog = false
                        selectedDocIds = emptySet()
                        scope.launch {
                            documents = withContext(Dispatchers.IO) {
                                repo.deleteDocuments(idsToDelete)
                            }
                        }
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSettings) {
        SettingsDialog(
            currentThemeMode = currentThemeMode,
            onThemeModeChange = onThemeModeChange,
            currentAccentColor = currentAccentColor,
            onAccentColorChange = onAccentColorChange,
            currentQuality = currentQuality,
            onQualityChange = {
                settings.setQuality(it)
                currentQuality = it
            },
            batchInterval = batchInterval,
            onBatchIntervalChange = {
                settings.setBatchIntervalSeconds(it)
                batchInterval = it
            },
            hasCustomFolder = saveTreeUri != null,
            onPickFolder = { folderPickerLauncher.launch(null) },
            onResetFolder = {
                settings.setSaveTreeUri(null)
                saveTreeUri = null
            },
            onExportBackup = {
                val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                backupLauncher.launch("DocScanner-Backup-$stamp.zip")
            },
            onImportBackup = {
                restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            },
            onDismiss = { showSettings = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    documents: List<ScannedDocument>,
    selectedDocIds: Set<String>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onScanClick: () -> Unit,
    onBatchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onOpenDoc: (ScannedDocument) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onShareSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onRenameDoc: (ScannedDocument) -> Unit,
    onExportPdf: (ScannedDocument) -> Unit,
    onSharePdf: (ScannedDocument) -> Unit,
    onDeleteDoc: (ScannedDocument) -> Unit
) {
    val isSelectionMode = selectedDocIds.isNotEmpty()

    Scaffold(
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel Selection")
                        }
                    },
                    title = {
                        Text(
                            "${selectedDocIds.size} selected",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        IconButton(onClick = onSelectAll) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                        }
                        IconButton(onClick = onShareSelected) {
                            Icon(Icons.Default.Share, contentDescription = "Share Selected")
                        }
                        IconButton(onClick = onDeleteSelected) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Selected")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("DocScanner", fontWeight = FontWeight.Bold) },
                    actions = {
                        if (documents.isNotEmpty()) {
                            IconButton(onClick = onSelectAll) {
                                Icon(Icons.Default.Checklist, contentDescription = "Select Documents")
                            }
                        }
                        IconButton(onClick = onSettingsClick) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (!isSelectionMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExtendedFloatingActionButton(
                        onClick = onBatchClick,
                        icon = { Icon(Icons.Default.BurstMode, contentDescription = "Batch") },
                        text = { Text("Batch") },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    ExtendedFloatingActionButton(
                        onClick = onScanClick,
                        icon = { Icon(Icons.Default.DocumentScanner, contentDescription = "Scan") },
                        text = { Text("Scan") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                placeholder = { Text("Search documents...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            if (documents.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "No scanned documents yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Tap Scan or Batch to start",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)
                ) {
                    items(documents, key = { it.id }) { doc ->
                        val isSelected = doc.id in selectedDocIds
                        DocumentCard(
                            document = doc,
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(doc.id) else onOpenDoc(doc)
                            },
                            onLongClick = { onToggleSelect(doc.id) },
                            onRename = { onRenameDoc(doc) },
                            onExportPdf = { onExportPdf(doc) },
                            onSharePdf = { onSharePdf(doc) },
                            onDelete = { onDeleteDoc(doc) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCard(
    document: ScannedDocument,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onExportPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dateStr = remember(document.createdAt) {
        SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date(document.createdAt))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(14.dp),
        colors = if (isSelected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
        border = if (isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() }
                )
                Spacer(Modifier.width(4.dp))
            }
            AsyncImage(
                model = document.pages.firstOrNull()?.processedPath?.let { File(it) },
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp, 82.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.LightGray),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${document.pages.size} page${if (document.pages.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = dateStr,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isSelectionMode) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export PDF") },
                            leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                            onClick = { menuExpanded = false; onExportPdf() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share PDF") },
                            leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = { menuExpanded = false; onSharePdf() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentEditorScreen(
    document: ScannedDocument,
    onBack: () -> Unit,
    onRenameClick: () -> Unit,
    onAddPageClick: () -> Unit,
    onExportPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onShareImage: (String) -> Unit,
    onApplyFilterAndRotate: (pageId: String, filter: ScanFilter, rotation: Int) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { document.pages.size })
    val currentPage = document.pages.getOrNull(pagerState.currentPage)
    var currentPageZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        currentPageZoomed = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column(modifier = Modifier.clickable(onClick = onRenameClick)) {
                        Text(
                            document.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Page ${pagerState.currentPage + 1} of ${document.pages.size}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onAddPageClick) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = "Add Page")
                    }
                    if (currentPage != null) {
                        IconButton(onClick = { onShareImage(currentPage.processedPath) }) {
                            Icon(Icons.Default.Image, contentDescription = "Share Image")
                        }
                    }
                    IconButton(onClick = onExportPdf) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF")
                    }
                    IconButton(onClick = onSharePdf) {
                        Icon(Icons.Default.Share, contentDescription = "Share PDF")
                    }
                }
            )
        },
        bottomBar = {
            if (currentPage != null) {
                Surface(tonalElevation = 3.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Filters", style = MaterialTheme.typography.labelLarge)
                            TextButton(
                                onClick = {
                                    onApplyFilterAndRotate(
                                        currentPage.id,
                                        currentPage.filter,
                                        (currentPage.rotationDegrees + 90) % 360
                                    )
                                }
                            ) {
                                Icon(Icons.Default.RotateRight, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Rotate 90°")
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(ScanFilter.entries) { filter ->
                                FilterChip(
                                    selected = currentPage.filter == filter,
                                    onClick = {
                                        onApplyFilterAndRotate(
                                            currentPage.id,
                                            filter,
                                            currentPage.rotationDegrees
                                        )
                                    },
                                    label = { Text(filter.label) }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !currentPageZoomed,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF1A1C1E))
        ) { pageIndex ->
            val page = document.pages[pageIndex]
            val isActivePage = pagerState.currentPage == pageIndex
            ZoomableScanPage(
                imagePath = page.processedPath,
                contentDescription = "Page ${pageIndex + 1}",
                resetKey = "${page.id}_${page.processedPath}",
                onZoomStateChange = { zoomed ->
                    if (isActivePage) {
                        currentPageZoomed = zoomed
                    }
                }
            )
        }
    }
}

@Composable
private fun ZoomableScanPage(
    imagePath: String,
    contentDescription: String,
    resetKey: String,
    onZoomStateChange: (Boolean) -> Unit
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(targetOffset: Offset, targetScale: Float): Offset {
        if (targetScale <= 1f || containerSize.width == 0 || containerSize.height == 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (targetScale - 1f)) / 2f
        val maxY = (containerSize.height * (targetScale - 1f)) / 2f
        return Offset(
            x = targetOffset.x.coerceIn(-maxX, maxX),
            y = targetOffset.y.coerceIn(-maxY, maxY)
        )
    }

    LaunchedEffect(scale, resetKey) {
        onZoomStateChange(scale > 1.01f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(resetKey) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val newScale = 2.5f
                            val centerX = containerSize.width / 2f
                            val centerY = containerSize.height / 2f
                            val targetOffset = Offset(
                                x = (centerX - tapOffset.x) * (newScale - 1f),
                                y = (centerY - tapOffset.y) * (newScale - 1f)
                            )
                            scale = newScale
                            offset = clampOffset(targetOffset, newScale)
                        }
                    }
                )
            }
            .pointerInput(resetKey) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        val shouldHandleTransform = pointerCount >= 2 || scale > 1.01f || zoomChange != 1f
                        if (shouldHandleTransform) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            val newOffset = if (newScale > 1.01f) {
                                clampOffset(offset + panChange, newScale)
                            } else {
                                Offset.Zero
                            }
                            scale = newScale
                            offset = newOffset
                            event.changes.forEach { change ->
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = File(imagePath),
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit
        )

        if (scale > 1.05f) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clickable {
                        scale = 1f
                        offset = Offset.Zero
                    },
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.65f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.ZoomOutMap,
                        contentDescription = "Reset Zoom",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f×", scale),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    currentThemeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    currentAccentColor: AccentColor,
    onAccentColorChange: (AccentColor) -> Unit,
    currentQuality: ScanQuality,
    onQualityChange: (ScanQuality) -> Unit,
    batchInterval: Int,
    onBatchIntervalChange: (Int) -> Unit,
    hasCustomFolder: Boolean,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Theme Mode", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ThemeMode.entries) { mode ->
                        FilterChip(
                            selected = currentThemeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text("Accent Color", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AccentColor.entries) { accent ->
                        FilterChip(
                            selected = currentAccentColor == accent,
                            onClick = { onAccentColorChange(accent) },
                            label = { Text(accent.label) }
                        )
                    }
                }

                Text("Scan & Export Quality", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ScanQuality.entries) { quality ->
                        FilterChip(
                            selected = currentQuality == quality,
                            onClick = { onQualityChange(quality) },
                            label = { Text(quality.label) }
                        )
                    }
                }

                Text("Batch Auto-Capture Interval", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5).forEach { sec ->
                        FilterChip(
                            selected = batchInterval == sec,
                            onClick = { onBatchIntervalChange(sec) },
                            label = { Text("${sec}s") }
                        )
                    }
                }

                Text("PDF Save Location", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                        Text(if (hasCustomFolder) "Change Folder" else "Choose Folder")
                    }
                    if (hasCustomFolder) {
                        TextButton(onClick = onResetFolder) {
                            Text("Default")
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Backup & Restore (All Scans)", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                        Text("Backup ZIP")
                    }
                    OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) {
                        Text("Restore ZIP")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

@Composable
private fun RenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Document") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
