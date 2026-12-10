package pt.checkinoffline

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pt.checkinoffline.presentation.CheckInNav
import pt.checkinoffline.presentation.CheckInViewModel
import pt.checkinoffline.presentation.theme.CheckInOfflineTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val factory = viewModelFactory {
            initializer { CheckInViewModel(application as CheckInApplication) }
        }
        val model = ViewModelProvider(this, factory)[CheckInViewModel::class.java]
        setContent {
            CheckInOfflineTheme { CheckInNav(model) }
        }
    }
}
