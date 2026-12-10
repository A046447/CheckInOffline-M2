package pt.checkinoffline.presentation

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.checkinoffline.data.local.Ticket

@Composable
fun TicketQrScreen(ticket: Ticket) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bitmap = remember(ticket.token) { qrBitmap(ticket.token) }
    val painter = remember(bitmap) {
        val image = bitmap.asImageBitmap()
        object : Painter() {
            override val intrinsicSize: Size = Size(image.width.toFloat(), image.height.toFloat())
            override fun DrawScope.onDraw() {
                drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None)
            }
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val stream = checkNotNull(context.contentResolver.openOutputStream(uri))
                    stream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
                "Imagem guardada."
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                "Não foi possível guardar a imagem."
            }
        }
    }
    Page {
        Text(ticket.participant, style = MaterialTheme.typography.headlineSmall)
        Label(if (ticket.usedAt == null) "Disponível" else "Já utilizado")
        Image(painter = painter, contentDescription = "QR Code do bilhete",
            modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f).background(Color.White))
        Text(ticket.token, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { export.launch("bilhete-${ticket.id.take(8)}.png") }) { Text("Guardar QR Code") }
        OutlinedButton(onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Código do bilhete", ticket.token))
            message = "Código copiado."
        }) { Text("Copiar código") }
        message?.let { Text(it) }
    }
}

private fun qrBitmap(value: String): Bitmap {
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 384, 384)
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK
        else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
