package ir.mahbod.docscanner.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import ir.mahbod.docscanner.util.DocumentDetector
import ir.mahbod.docscanner.util.DocumentQuad
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.Executors

@Composable
fun BatchScannerScreen(
    isAutoMode: Boolean,
    intervalSeconds: Int,
    onDone: (List<Pair<Uri, DocumentQuad?>>) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            Toast.makeText(context, "Camera permission required for Batch Mode", Toast.LENGTH_SHORT).show()
            onCancel()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val capturedItems = remember { mutableStateListOf<Pair<Uri, DocumentQuad?>>() }
    var isPaused by remember { mutableStateOf(false) }
    var detectedQuad by remember { mutableStateOf<DocumentQuad?>(null) }
    var countdown by remember(intervalSeconds) { mutableIntStateOf(intervalSeconds) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdown() }
    }

    fun captureNow() {
        val capture = imageCapture ?: return
        val quadSnapshot = detectedQuad
        val batchDir = File(context.cacheDir, "batch").apply { mkdirs() }
        val photoFile = File(batchDir, "batch_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    capturedItems.add(Uri.fromFile(photoFile) to quadSnapshot)
                }

                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(context, "Capture failed: ${exception.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Only tick countdown & auto-capture in Auto Mode when a document is actually detected in frame
    LaunchedEffect(isAutoMode, isPaused, intervalSeconds, detectedQuad != null) {
        if (!isAutoMode || isPaused || detectedQuad == null) {
            countdown = intervalSeconds
            return@LaunchedEffect
        }
        while (isAutoMode && !isPaused && detectedQuad != null) {
            for (sec in intervalSeconds downTo 1) {
                if (!isAutoMode || isPaused || detectedQuad == null) break
                countdown = sec
                delay(1000L)
            }
            if (isAutoMode && !isPaused && detectedQuad != null) {
                captureNow()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    imageCapture = capture

                    var lastAnalyzed = 0L
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analyzer ->
                            analyzer.setAnalyzer(analysisExecutor) { imageProxy ->
                                val now = System.currentTimeMillis()
                                if (now - lastAnalyzed >= 200L) {
                                    lastAnalyzed = now
                                    val plane = imageProxy.planes[0]
                                    val buffer = plane.buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    val quad = DocumentDetector.detectFromLuma(
                                        luma = bytes,
                                        width = imageProxy.width,
                                        height = imageProxy.height,
                                        stride = plane.rowStride
                                    )
                                    detectedQuad = quad
                                }
                                imageProxy.close()
                            }
                        }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture,
                            analysis
                        )
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        // Live document bounding box overlay
        detectedQuad?.let { quad ->
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(quad.topLeft.x * w, quad.topLeft.y * h)
                    lineTo(quad.topRight.x * w, quad.topRight.y * h)
                    lineTo(quad.bottomRight.x * w, quad.bottomRight.y * h)
                    lineTo(quad.bottomLeft.x * w, quad.bottomLeft.y * h)
                    close()
                }
                drawPath(
                    path = path,
                    color = Color(0xFF00E676),
                    style = Stroke(width = 6f)
                )
            }
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
            }

            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(20.dp)
            ) {
                val statusText = when {
                    !isAutoMode && detectedQuad != null -> "Manual • Doc ready • ${capturedItems.size}"
                    !isAutoMode -> "Manual Batch • ${capturedItems.size} pages"
                    isPaused -> "Paused • ${capturedItems.size} pages"
                    detectedQuad == null -> "Looking for document... • ${capturedItems.size}"
                    else -> "Doc detected • ${countdown}s • ${capturedItems.size}"
                }
                Text(
                    text = statusText,
                    color = if (detectedQuad != null && (!isAutoMode || !isPaused)) Color(0xFF00E676) else Color.White,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }

            if (isAutoMode) {
                IconButton(
                    onClick = { isPaused = !isPaused },
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)
                ) {
                    Icon(
                        if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPaused) "Resume" else "Pause",
                        tint = Color.White
                    )
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }

        // Bottom controls + thumbnail strip with delete button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            if (capturedItems.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    itemsIndexed(capturedItems) { index, (uri, _) ->
                        Box(modifier = Modifier.size(64.dp, 84.dp)) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Page ${index + 1}",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            IconButton(
                                onClick = { capturedItems.removeAt(index) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(22.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Delete",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FloatingActionButton(
                    onClick = { captureNow() },
                    containerColor = Color.White,
                    contentColor = Color.Black
                ) {
                    Icon(Icons.Default.Camera, contentDescription = "Snap Now")
                }

                ExtendedFloatingActionButton(
                    onClick = { onDone(capturedItems.toList()) },
                    icon = { Icon(Icons.Default.Check, contentDescription = "Done") },
                    text = { Text("Done (${capturedItems.size})") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}
