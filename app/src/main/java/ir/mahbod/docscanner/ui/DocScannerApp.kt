package ir.mahbod.docscanner.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import ir.mahbod.docscanner.data.DocumentRepository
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocScannerApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    val repo = remember { DocumentRepository(context) }
    val scope = rememberCoroutineScope()

    var documents by remember { mutableStateOf(repo.loadDocuments()) }
    var selectedDoc by remember { mutableStateOf<ScannedDocument?>(null) }
    var appendTargetDocId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var renameDoc by remember { mutableStateOf<ScannedDocument?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    val scannerOptions = remember {
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    }
    val scanner = remember { GmsDocumentScanning.getClient(scannerOptions) }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val uris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) {
                scope.launch {
                    isProcessing = true
                    val targetId = appendTargetDocId
                    val updatedDoc = withContext(Dispatchers.IO) {
                        if (targetId != null) {
                            repo.appendPagesToDocument(targetId, uris)
                        } else {
                            repo.createDocumentFromUris(uris)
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

    fun exportPdfToDownloads(doc: ScannedDocument) {
        scope.launch {
            isProcessing = true
            val uri = withContext(Dispatchers.IO) { PdfExporter.saveToDownloads(context, doc) }
            isProcessing = false
            val msg = if (uri != null) {
                "Saved to Downloads/DocScanner/${doc.name}.pdf"
            } else {
                "Failed to export PDF"
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val activeDoc = selectedDoc
        if (activeDoc == null) {
            HomeScreen(
                documents = documents.filter {
                    searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true)
                },
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                onScanClick = { launchScanner(null) },
                onOpenDoc = { selectedDoc = it },
                onRenameDoc = { renameDoc = it },
                onExportPdf = { exportPdfToDownloads(it) },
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
                onExportPdf = { exportPdfToDownloads(activeDoc) },
                onSharePdf = { sharePdf(activeDoc) },
                onApplyFilterAndRotate = { pageId, filter, rotation ->
                    scope.launch {
                        isProcessing = true
                        val updated = withContext(Dispatchers.IO) {
                            repo.updatePageFilterAndRotation(activeDoc.id, pageId, filter, rotation)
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    documents: List<ScannedDocument>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onScanClick: () -> Unit,
    onOpenDoc: (ScannedDocument) -> Unit,
    onRenameDoc: (ScannedDocument) -> Unit,
    onExportPdf: (ScannedDocument) -> Unit,
    onSharePdf: (ScannedDocument) -> Unit,
    onDeleteDoc: (ScannedDocument) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DocScanner", fontWeight = FontWeight.Bold) }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onScanClick,
                icon = { Icon(Icons.Default.DocumentScanner, contentDescription = "Scan") },
                text = { Text("Scan") }
            )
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
                            "Tap Scan to capture or import pages",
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
                        DocumentCard(
                            document = doc,
                            onClick = { onOpenDoc(doc) },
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

@Composable
private fun DocumentCard(
    document: ScannedDocument,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentEditorScreen(
    document: ScannedDocument,
    onBack: () -> Unit,
    onRenameClick: () -> Unit,
    onAddPageClick: () -> Unit,
    onExportPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onApplyFilterAndRotate: (pageId: String, filter: ScanFilter, rotation: Int) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { document.pages.size })
    val currentPage = document.pages.getOrNull(pagerState.currentPage)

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
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF1A1C1E))
        ) { pageIndex ->
            val page = document.pages[pageIndex]
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = File(page.processedPath),
                    contentDescription = "Page ${pageIndex + 1}",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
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
