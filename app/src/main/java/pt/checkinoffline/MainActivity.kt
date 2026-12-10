package pt.checkinoffline

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.checkinoffline.presentation.scanner.CameraPreview
import java.text.DateFormat
import java.util.Date

private const val TEST_TICKET = "CIO1-22222222-2222-4222-8222-222222222221"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val history = LocalHistory(applicationContext)
        setContent { MaterialTheme { CheckIn(history) } }
    }
}

@Composable
private fun CheckIn(history: LocalHistory) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf("events") }
    var result by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var records by remember { mutableStateOf(emptyList<Validation>()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) page = "scan" else error = "É necessária permissão para usar a câmara."
    }
    LaunchedEffect(page) {
        if (page == "history") records = withContext(Dispatchers.IO) { history.all() }
    }
    BackHandler(enabled = page != "events") { if (!busy) page = if (page == "event") "events" else "event" }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("CheckIn Offline", style = MaterialTheme.typography.headlineMedium)
            if (page != "events") {
                OutlinedButton(enabled = !busy, onClick = {
                    error = ""
                    page = if (page == "event") "events" else "event"
                }) { Text("Voltar") }
            }
            when (page) {
                "events" -> {
                    Text("Seleciona um evento")
                    Button(onClick = { page = "event" }) { Text("Encontro de demonstração") }
                }
                "event" -> {
                    Text("Encontro de demonstração", style = MaterialTheme.typography.titleLarge)
                    Button(onClick = {
                        error = ""
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            page = "scan"
                        } else {
                            permission.launch(Manifest.permission.CAMERA)
                        }
                    }) { Text("Ler QR Code") }
                    OutlinedButton(onClick = { error = ""; page = "history" }) { Text("Ver histórico") }
                }
                "scan" -> {
                    Text(if (busy) "A validar…" else "Enquadra o QR Code do bilhete")
                    CameraPreview(
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        onCode = { token ->
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        result = withContext(Dispatchers.IO) { history.validate(token) }
                                        page = "result"
                                    } catch (failure: android.database.sqlite.SQLiteException) {
                                        error = "Não foi possível guardar a validação."
                                        page = "event"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                        onError = { message -> error = message; page = "event" },
                        canRead = { !busy },
                    )
                }
                "result" -> {
                    Text(result, style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { page = "scan" }) { Text("Ler outro bilhete") }
                    OutlinedButton(onClick = { page = "history" }) { Text("Ver histórico") }
                }
                "history" -> {
                    Text("Histórico do evento", style = MaterialTheme.typography.titleLarge)
                    if (records.isEmpty()) Text("Ainda não há validações.")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(records) { record ->
                            Text(record.outcome)
                            Text(DateFormat.getDateTimeInstance().format(Date(record.timestamp)), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

private data class Validation(val outcome: String, val timestamp: Long)

private class LocalHistory(context: Context) : SQLiteOpenHelper(context, "checkin-basic.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE validations (id INTEGER PRIMARY KEY, outcome TEXT NOT NULL, recorded_at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun validate(token: String): String {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val outcome = when {
                token != TEST_TICKET -> "Desconhecido"
                db.rawQuery("SELECT 1 FROM validations WHERE outcome = ? LIMIT 1", arrayOf("Válido"))
                    .use { it.moveToFirst() } -> "Já utilizado"
                else -> "Válido"
            }
            db.insertOrThrow("validations", null, ContentValues().apply {
                put("outcome", outcome)
                put("recorded_at", System.currentTimeMillis())
            })
            db.setTransactionSuccessful()
            return outcome
        } finally {
            db.endTransaction()
        }
    }

    fun all(): List<Validation> = readableDatabase.rawQuery(
        "SELECT outcome, recorded_at FROM validations ORDER BY id DESC", null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Validation(cursor.getString(0), cursor.getLong(1)))
        }
    }
}
