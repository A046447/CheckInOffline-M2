package pt.checkinoffline.presentation.scanner

import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
fun CameraPreview(
    modifier: Modifier,
    onCode: (String) -> Unit,
    onError: (String) -> Unit,
    canRead: () -> Boolean = { true },
) {
    val ready = rememberUpdatedState(canRead)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val deliver = rememberUpdatedState(onCode)
    val fail = rememberUpdatedState(onError)
    DisposableEffect(context, owner, view) {
        var active = true
        var lastCode: String? = null
        var blankFrames = 0
        var provider: ProcessCameraProvider? = null
        val scanner = qrScanner()
        val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val pending = ProcessCameraProvider.getInstance(context)
        pending.addListener({
            if (active) {
                try {
                    val cameraProvider = pending.get()
                    provider = cameraProvider
                    val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else CameraSelector.DEFAULT_FRONT_CAMERA
                    analysis.setAnalyzer(executor) { image ->
                        if (!active || !ready.value()) image.close()
                        else analyze(scanner, image, onCode = { code ->
                            if (active && ready.value()) {
                                if (code == null) {
                                    blankFrames++
                                    if (blankFrames >= 5) lastCode = null
                                } else {
                                    blankFrames = 0
                                    if (code != lastCode) {
                                        lastCode = code
                                        deliver.value(code)
                                    }
                                }
                            }
                        }, onFailure = {
                            if (active) fail.value("Não foi possível analisar a imagem da câmara.")
                        })
                    }
                    cameraProvider.bindToLifecycle(owner, selector, preview, analysis)
                } catch (_: Exception) {
                    fail.value("Não foi possível abrir a câmara.")
                }
            }
        }, executor)
        onDispose {
            active = false
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            scanner.close()
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

private fun qrScanner() = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
)

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun analyze(scanner: BarcodeScanner, proxy: ImageProxy, onCode: (String?) -> Unit, onFailure: () -> Unit) {
    val media = proxy.image
    if (media == null) {
        proxy.close()
        return
    }
    try {
        scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes -> onCode(codes.firstNotNullOfOrNull { it.rawValue }) }
            .addOnFailureListener { onFailure() }
            .addOnCompleteListener { proxy.close() }
    } catch (_: Exception) {
        proxy.close()
        onFailure()
    }
}

suspend fun readQrImage(image: InputImage): String? = suspendCancellableCoroutine { continuation ->
    val scanner = qrScanner()
    try {
        scanner.process(image).addOnCompleteListener { task ->
            scanner.close()
            if (!continuation.isActive) return@addOnCompleteListener
            if (task.isSuccessful) continuation.resume(task.result.firstNotNullOfOrNull { it.rawValue })
            else continuation.resumeWithException(task.exception ?: IllegalStateException("Leitura interrompida"))
        }
    } catch (error: Exception) {
        scanner.close()
        continuation.resumeWithException(error)
    }
}
