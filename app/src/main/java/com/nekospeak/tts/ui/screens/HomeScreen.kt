package com.nekospeak.tts.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.nekospeak.tts.data.PrefsManager
import com.nekospeak.tts.ui.navigation.Screen
import com.nekospeak.tts.ui.selectMainTab

@Composable
fun HomeScreen(navController: NavController) {
    val context = LocalContext.current
    val prefs = remember { PrefsManager.forApp(context) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 96.dp).testTag("home-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Home", style = MaterialTheme.typography.titleMedium)
        }
        Text("VoiceHub", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Free offline text-to-speech with neural voices, including Vietnamese. " +
                "Pick a voice, preview it, and use VoiceHub as your system speech engine.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Status", style = MaterialTheme.typography.titleMedium)
                Text("Engine: ${prefs.currentModel}", style = MaterialTheme.typography.bodyMedium)
                Text("Voice: ${prefs.currentVoice}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (prefs.isOnboardingComplete) "Setup complete" else "Setup not finished",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { navController.selectMainTab(Screen.Voices.route) }) { Text("Voices") }
            OutlinedButton(onClick = { navController.selectMainTab(Screen.Settings.route) }) { Text("Settings") }
        }
    }
}
