package pt.checkinoffline.presentation.scanner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.checkinoffline.data.local.Entry
import pt.checkinoffline.data.local.Event
import pt.checkinoffline.domain.ValidationMode
import pt.checkinoffline.presentation.ErrorText
import pt.checkinoffline.presentation.Field
import pt.checkinoffline.presentation.Label
import pt.checkinoffline.presentation.Page
import pt.checkinoffline.presentation.ScanState

@Composable
fun ScannerScreen(
    event: Event,
    mode: ValidationMode,
    scan: ScanState,
    clear: () -> Unit,
    submit: (String) -> Unit,
    result: (Entry) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cameraExists = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    var cameraOpen by rememberSaveable { mutableStateOf(false) }
    var cameraError by rememberSaveable { mutableStateOf<String?>(null) }
    var imageError by rememberSaveable { mutableStateOf<String?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var readingImage by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraOpen = it
        cameraError = if (it) null else "Permissão da câmara recusada. Podes ativá-la nas definições do Android."
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            readingImage = true
            scope.launch {
                try {
                    val input = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
                    val detected = readQrImage(input)
                    if (detected == null) imageError = "A imagem não contém um QR Code legível."
                    else submit(detected)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    imageError = "Não foi possível ler a imagem."
                } finally {
                    readingImage = false
                }
            }
        }
    }

    LaunchedEffect(scan.entry?.id) { scan.entry?.let(result) }
    Page {
        Text(event.name, style = MaterialTheme.typography.headlineSmall)
        Label(if (mode == ValidationMode.LOCAL) "Validação local" else "Validação online")
        if (scan.busy || readingImage) {
            CircularProgressIndicator()
            Text(if (scan.busy) "A validar o bilhete…" else "A ler a imagem…")
        } else if (scan.error != null) {
            ErrorText(scan.error)
            Button(onClick = {
                cameraOpen = false
                clear()
            }) { Text("Voltar a validar") }
        } else if (scan.entry == null) {
            if (cameraExists && cameraOpen) {
                Text("Enquadra o QR Code na câmara.")
                CameraPreview(
                    Modifier.fillMaxWidth().aspectRatio(1.18f),
                    onCode = submit,
                    onError = { cameraOpen = false; cameraError = it },
                )
                OutlinedButton(onClick = { cameraOpen = false }) { Text("Fechar câmara") }
            } else {
                if (cameraExists) {
                    Button(onClick = {
                        cameraError = null
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED
                        ) cameraOpen = true else permission.launch(Manifest.permission.CAMERA)
                    }) { Text("Abrir câmara") }
                } else {
                    Text("A câmara não está disponível neste dispositivo.")
                }
                ErrorText(cameraError)
                OutlinedButton(onClick = {
                    imageError = null
                    pickImage.launch("image/*")
                }) { Text("Ler QR Code de uma imagem") }
                ErrorText(imageError)
                Field(code, { code = it }, "Código do bilhete")
                OutlinedButton(onClick = { submit(code) }, enabled = code.isNotBlank()) {
                    Text("Validar código introduzido")
                }
            }
        }
    }
}
