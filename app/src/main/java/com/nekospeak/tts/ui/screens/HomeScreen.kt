package com.nekospeak.tts.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import com.nekospeak.tts.BuildConfig

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.nekospeak.tts.data.PrefsManager
import com.nekospeak.tts.ui.navigation.Screen
import com.nekospeak.tts.ui.selectMainTab

// Purpose: app links / developer info / voluntary support, adapted from SeeLess Home cards.
object VoiceHubAppInfo {
    const val DEVELOPER_NAME = "Trần Mạnh Tuấn"
    const val DEVELOPER_EMAIL = "tuantran93hb@gmail.com"
    const val GITHUB_URL = "https://github.com/TranManhTuanLabs/VoiceHub-TTS-Engine"
    const val FACEBOOK_URL = "https://facebook.com"
    const val BANK_NAME = "BIDV (Bank for Investment and Development of Vietnam)"
    const val BANK_ACCOUNT = "2600786466"
    const val BANK_HOLDER = "TRAN MANH TUAN"
}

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
            Button(onClick = { navController.selectMainTab(Screen.Voices) }) { Text("Voices") }
            OutlinedButton(onClick = { navController.selectMainTab(Screen.Settings) }) { Text("Settings") }
        }
        // Purpose: Developer / Project card copied from SeeLess, adapted to VoiceHub.
        BorderCard {
            Text("Developer / Project", style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                TextButton(onClick = { openUrl(context, VoiceHubAppInfo.GITHUB_URL) }) { Text("GitHub") }
                TextButton(onClick = { openUrl(context, VoiceHubAppInfo.FACEBOOK_URL) }) { Text("Facebook") }
            }
            Text(VoiceHubAppInfo.DEVELOPER_NAME, style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:${VoiceHubAppInfo.DEVELOPER_EMAIL}")
                    })
                }
            }) {
                Icon(Icons.Filled.Email, contentDescription = null)
                Text("  ${VoiceHubAppInfo.DEVELOPER_EMAIL}")
            }
            Text("Version ${BuildConfig.VERSION_NAME} · based on NekoSpeak (MIT)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }

        // Purpose: Support card copied from SeeLess, adapted to VoiceHub.
        BorderCard {
            Text("☕ Support VoiceHub", style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(
                "If VoiceHub is useful to you, you can support the project by buying me a coffee.\n\n" +
                    "Nếu VoiceHub hữu ích với bạn, bạn có thể ủng hộ dự án bằng một ly cà phê.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Bank Transfer", style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(VoiceHubAppInfo.BANK_NAME, style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth())
            Text("Account: ${VoiceHubAppInfo.BANK_ACCOUNT}",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text("Holder:", style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth())
            Text(VoiceHubAppInfo.BANK_HOLDER, style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("BIDV account", VoiceHubAppInfo.BANK_ACCOUNT))
                    Toast.makeText(context, "Account number copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy account number") }
                TextButton(onClick = {
                    Toast.makeText(context, "QR coming soon", Toast.LENGTH_SHORT).show()
                }) { Text("Show QR") }
            }
            Text("Thank you for using VoiceHub ❤️", style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

// Purpose: border-only card (no surface fill), SeeLess Home card design.
@Composable
private fun BorderCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
