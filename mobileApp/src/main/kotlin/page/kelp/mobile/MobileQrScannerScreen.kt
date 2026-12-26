package page.kelp.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.delay
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.sync.ParsedPairingInput
import page.kelp.core.sync.SyncCrypto
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 100% Open-Source QR Code Scanner powered by AndroidX CameraX + ZXing-Core
 * (zero Google Play Services dependency — works on GrapheneOS, LineageOS, and standard Android).
 *
 * Optimized for TV & Desktop screens:
 * - High-resolution 1280x720 analysis stream via [ResolutionSelector]
 * - Continuous auto-focus + tap-to-focus metering
 * - Multi-pass ZXing decoding (center ROI + full frame, HybridBinarizer + GlobalHistogramBinarizer + inverted)
 * - Validates KELP pairing payloads before locking so stray non-KELP QR codes never freeze the scanner.
 */
@Composable
fun MobileQrScannerScreen(
    onQrDecoded: (String) -> Unit,
    onClose: () -> Unit
) {
    val s = LocalKelpStrings.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var manualCode by remember { mutableStateOf("") }
    var showManualFallback by remember { mutableStateOf(false) }
    var invalidQrFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(invalidQrFeedback) {
        if (invalidQrFeedback != null) {
            delay(2_200L)
            invalidQrFeedback = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val alreadyHandled = remember { AtomicBoolean(false) }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasCameraPermission && !showManualFallback) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        setOnTouchListener { v, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                val cam = boundCamera
                                if (cam != null) {
                                    val point = meteringPointFactory.createPoint(event.x, event.y)
                                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                        .build()
                                    runCatching { cam.cameraControl.startFocusAndMetering(action) }
                                }
                                v.performClick()
                            }
                            true
                        }
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        runCatching {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val reader = MultiFormatReader().apply {
                                setHints(
                                    mapOf(
                                        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                        DecodeHintType.TRY_HARDER to true,
                                        DecodeHintType.CHARACTER_SET to "UTF-8"
                                    )
                                )
                            }
                            val resolutionSelector = ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()
                            val analysis = ImageAnalysis.Builder()
                                .setResolutionSelector(resolutionSelector)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    if (!alreadyHandled.get()) {
                                        decodeQrFromImageProxy(imageProxy, reader)?.let { decoded ->
                                            val parsed = SyncCrypto.parsePairingInput(decoded)
                                            if (parsed !is ParsedPairingInput.Invalid) {
                                                if (alreadyHandled.compareAndSet(false, true)) {
                                                    previewView.post { onQrDecoded(decoded) }
                                                }
                                            } else {
                                                previewView.post {
                                                    invalidQrFeedback = s.syncQrInvalidCodeToast
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }
                            cameraProvider.unbindAll()
                            val camera = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                            boundCamera = camera
                            // Kick off initial center auto-focus for crisp TV/monitor QR lock
                            previewView.post {
                                if (previewView.width > 0 && previewView.height > 0) {
                                    val centerPt = previewView.meteringPointFactory.createPoint(
                                        previewView.width / 2f,
                                        previewView.height / 2f
                                    )
                                    val afAction = FocusMeteringAction.Builder(centerPt, FocusMeteringAction.FLAG_AF)
                                        .setAutoCancelDuration(4, TimeUnit.SECONDS)
                                        .build()
                                    runCatching { camera.cameraControl.startFocusAndMetering(afAction) }
                                }
                            }
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            // Monochrome viewfinder frame
            Canvas(modifier = Modifier.align(Alignment.Center).size(256.dp)) {
                val len = 32.dp.toPx()
                val stroke = 3.5.dp.toPx()
                val w = size.width
                val h = size.height
                drawLine(Color.White, Offset(0f, len), Offset(0f, 0f), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, 0f), Offset(len, 0f), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(w - len, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(w, 0f), Offset(w, len), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, h - len), Offset(0f, h), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, h), Offset(len, h), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(w - len, h), Offset(w, h), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(w, h), Offset(w, h - len), stroke, StrokeCap.Round)
            }
        } else {
            // Permission denied or manual entry mode
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                KelpIcon(icon = KelpIconType.QR_SCAN, color = Color.White, size = 36.dp)
                Text(
                    text = if (showManualFallback) s.qrScannerEnterCodeTitle else s.qrScannerNoCameraPermission,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = s.qrScannerEnterCodeDesc,
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                MobileTextFieldBox(
                    value = manualCode,
                    onValueChange = { manualCode = it },
                    placeholder = s.syncPairInputPlaceholder
                )
                MobilePrimaryButton(
                    text = s.qrScannerConnectDevice,
                    icon = KelpIconType.CHECK,
                    onClick = {
                        if (manualCode.isNotBlank()) onQrDecoded(manualCode.trim())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (!hasCameraPermission) {
                    MobileSecondaryButton(
                        text = s.qrScannerGrantCamera,
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Top controls
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.7f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.CLOSE, color = Color.White, size = 18.dp)
            }

            if (hasCameraPermission && !showManualFallback) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (torchEnabled) Color.White else Color.Black.copy(alpha = 0.7f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .clickable {
                            torchEnabled = !torchEnabled
                            boundCamera?.cameraControl?.enableTorch(torchEnabled)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(
                        icon = KelpIconType.BRIGHTNESS,
                        color = if (torchEnabled) Color.Black else Color.White,
                        size = 18.dp
                    )
                }
            }
        }

        // Bottom caption & manual fallback switch
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (invalidQrFeedback != null) {
                Text(
                    text = invalidQrFeedback!!,
                    color = Color.Black,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            } else if (hasCameraPermission && !showManualFallback) {
                Text(
                    text = "${s.qrScannerPointCamera}\n${s.syncQrTapToFocusHint}",
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            MobileSecondaryButton(
                text = if (showManualFallback) s.qrScannerBackToCamera else s.qrScannerEnterCodeManual,
                onClick = { showManualFallback = !showManualFallback }
            )
        }
    }
}

private fun decodeQrFromImageProxy(imageProxy: ImageProxy, reader: MultiFormatReader): String? {
    val plane = imageProxy.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining())
    buffer.get(data)

    val width = imageProxy.width
    val height = imageProxy.height
    val rowStride = plane.rowStride

    val yData = if (rowStride == width) {
        data
    } else {
        val compact = ByteArray(width * height)
        for (row in 0 until height) {
            val srcOffset = row * rowStride
            val len = minOf(width, data.size - srcOffset).coerceAtLeast(0)
            if (len > 0) {
                System.arraycopy(data, srcOffset, compact, row * width, len)
            }
        }
        compact
    }

    fun tryDecode(source: LuminanceSource, useGlobalHistogram: Boolean): String? {
        val binarizer = if (useGlobalHistogram) GlobalHistogramBinarizer(source) else HybridBinarizer(source)
        return runCatching { reader.decodeWithState(BinaryBitmap(binarizer)).text }
            .getOrNull()
            .also { reader.reset() }
    }

    // 1. Center 72% square ROI (fastest lock on TV/monitor QR codes inside the viewfinder)
    val roiSize = (minOf(width, height) * 0.72f).toInt().coerceAtLeast(160).coerceAtMost(minOf(width, height))
    val roiLeft = ((width - roiSize) / 2).coerceAtLeast(0)
    val roiTop = ((height - roiSize) / 2).coerceAtLeast(0)
    val roiSource = PlanarYUVLuminanceSource(yData, width, height, roiLeft, roiTop, roiSize, roiSize, false)

    tryDecode(roiSource, useGlobalHistogram = false)?.let { return it }
    tryDecode(roiSource, useGlobalHistogram = true)?.let { return it }

    // 2. Full frame fallback (handles off-center or large close-up QR codes)
    val fullSource = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
    tryDecode(fullSource, useGlobalHistogram = false)?.let { return it }
    tryDecode(fullSource, useGlobalHistogram = true)?.let { return it }

    // 3. Inverted luminance fallback (handles high-contrast OLED glare / inverted captures)
    tryDecode(roiSource.invert(), useGlobalHistogram = false)?.let { return it }
    return null
}
