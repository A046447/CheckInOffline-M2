package pt.checkinoffline.presentation

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun WelcomeScreen(open: () -> Unit) {
    Page {
        Text("Validação de bilhetes", style = MaterialTheme.typography.headlineMedium)
        Text("Cria um evento ou começa pelo evento de demonstração. Podes validar os bilhetes guardados mesmo sem Internet.")
        Button(onClick = open) { Text("Abrir painel") }
    }
}
