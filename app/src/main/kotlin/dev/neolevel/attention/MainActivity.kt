package dev.neolevel.attention

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.activity.enableEdgeToEdge
import dev.neolevel.attention.ui.shell.AttentionApp
import dev.neolevel.attention.domain.settings.ThemePreference
import dev.neolevel.attention.ui.theme.AttentionTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AttentionApplication).container
        setContent {
            val theme by container.observeThemePreference()
                .collectAsState(initial = ThemePreference.SYSTEM)
            val systemDark = isSystemInDarkTheme()
            AttentionTheme(
                darkTheme = when (theme) {
                    ThemePreference.SYSTEM -> systemDark
                    ThemePreference.LIGHT -> false
                    ThemePreference.DARK -> true
                },
            ) {
                AttentionApp(container = container)
            }
        }
    }
}