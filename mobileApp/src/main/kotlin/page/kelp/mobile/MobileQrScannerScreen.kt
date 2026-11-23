package page.kelp.mobile

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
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
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 100% Open-Source QR Code Scanner powered by AndroidX CameraX + ZXing-Core
 * (zero Google Play Services dependency — works on GrapheneOS, LineageOS, and standard Android).
 */
@Composable
fun MobileQrScannerScreen(
    onQrDecoded: (String) -> Unit,
    onClose: () -> Unit
) {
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
                    val previewView = PreviewView(ctx)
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
                                        DecodeHintType.TRY_HARDER to true
                                    )
                                )
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                decodeQrFromImageProxy(imageProxy, reader)?.let { decoded ->
                                    if (alreadyHandled.compareAndSet(false, true)) {
                                        previewView.post { onQrDecoded(decoded) }
                                    }
                                }
                                imageProxy.close()
                            }
                            cameraProvider.unbindAll()
                            boundCamera = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            // Monochrome viewfinder frame
            Canvas(modifier = Modifier.align(Alignment.Center).size(248.dp)) {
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
                    text = if (showManualFallback) "Zadat párovací kód ručně" else "Přístup ke kameře není povolen",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Zadejte 6znakový párovací kód (např. K7M-4P9) nebo vložte celý synchronizační klíč.",
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                MobileTextFieldBox(
                    value = manualCode,
                    onValueChange = { manualCode = it },
                    placeholder = "Např. K7M-4P9 nebo kelp://pair?…"
                )
                MobilePrimaryButton(
                    text = "Připojit zařízení",
                    icon = KelpIconType.CHECK,
                    onClick = {
                        if (manualCode.isNotBlank()) onQrDecoded(manualCode.trim())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (!hasCameraPermission) {
                    MobileSecondaryButton(
                        text = "Povolit kameru",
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
            if (hasCameraPermission && !showManualFallback) {
                Text(
                    text = "Namiřte kameru na QR kód v KELP na Android TV nebo Desktopu",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            MobileSecondaryButton(
                text = if (showManualFallback) "Zpět na skenování kamerou" else "Zadat kód ručně",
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

    val source = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    return runCatching { reader.decodeWithState(bitmap).text }.getOrNull()
        .also { reader.reset() }
}
