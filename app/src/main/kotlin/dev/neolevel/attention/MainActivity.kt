package dev.neolevel.attention

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.neolevel.attention.ui.inbox.AttentionApp
import dev.neolevel.attention.ui.theme.AttentionTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AttentionApplication).container
        setContent {
            AttentionTheme {
                AttentionApp(container = container)
            }
        }
    }
}