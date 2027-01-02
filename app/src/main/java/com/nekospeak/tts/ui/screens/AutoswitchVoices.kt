package com.nekospeak.tts.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nekospeak.tts.data.*
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Autoswitch voices: the per-language voice the reader routes to, shown and
 * chosen inline on the Voices tab. Choices persist in [ReaderPreferences]
 * (the same store reader routing reads), so picking one here is honored by
 * read-aloud without changing the main voice. Only downloaded/installed
 * models and voices are offered, via [ReaderModelInventory].
 */
@Composable
internal fun AutoswitchVoicesSection(onAllLanguages: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ReaderPreferences(ctx) }
    val current = remember(ctx) { PrefsManager.forApp(ctx) }
    var revision by remember { mutableIntStateOf(0) }
    var auto by remember { mutableStateOf(prefs.automatic) }
    var choosing by remember { mutableStateOf<String?>(null) }; var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val banks by produceState<List<ReaderBank>?>(null, ctx, revision) {
        value = withContext(Dispatchers.IO) {
            ReaderModelInventory(ctx)
                .banks(current.currentModel, null, emptyList())
                .filter { it.voices.isNotEmpty() }
                .toList()
        }
    }
    // Vietnamese and English always, plus any other language already saved.
    val languages = remember(revision) {
        (listOf("vi", "en") + prefs.languages()).distinct()
    }
    fun compatible(lang: String) = banks.orEmpty().map { b ->
        ReaderBank(b.model, b.voices.filter { ReaderVoices.voiceIdToLocale(it).language == lang })
    }.filter { it.voices.isNotEmpty() }
    fun label(choice: ReaderVoiceChoice?) = choice?.let {
        "${modelName(it.model)} \u00b7 ${readerVoiceName(ctx, it.model, it.voice)}"
    }
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("autoswitch-voices"),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.testTag("autoswitch-toggle"), verticalAlignment = Alignment.CenterVertically) { Text("Autoswitch voices", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); Text(if (expanded) "\u25be" else "\u25b8", style = MaterialTheme.typography.titleMedium) }; if (expanded) {
            Text(
                "Voice used per language when reading aloud. Picking one saves it for that language only.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!auto) {
                Text(
                    "Automatic language matching is off, so these are inactive.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { prefs.automatic = true; auto = true }) {
                    Text("Enable language matching")
                }
            }
            if (banks == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                languages.forEach { lang ->
                    val compat = compatible(lang)
                    val saved = remember(lang, revision) { prefs.preferred(lang) }
                    val active = remember(lang, revision) { prefs.active(lang) }
                    val savedInstalled = saved != null && compat.any {
                        it.model == saved.model && saved.voice in it.voices
                    }
                    val recommended = BlindReaderPolicy.choices(
                        lang, null, null, current.currentVoice, compat.asSequence(),
                    ) { ReaderVoices.voiceIdToLocale(it).language }.firstOrNull()
                    val routed = active?.takeIf { savedInstalled } ?: recommended
                    val routedLabel = label(routed)
                        ?: if (prefs.basicFallback) "Basic offline voice if supported"
                        else "No downloaded voice for this language"
                    val source = when {
                        active != null && savedInstalled -> "Saved choice"
                        saved != null && !savedInstalled -> "Saved choice not downloaded \u00b7 automatic"
                        saved != null -> "Saved choice paused \u00b7 automatic"
                        else -> "Automatic"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${Locale.forLanguageTag(lang).displayLanguage} ($lang) \u2192 $routedLabel",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(source, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(
                            onClick = { choosing = lang },
                            modifier = Modifier.testTag("autoswitch-choose-$lang"),
                        ) { Text("Choose") }
                    }
                }
            }
            TextButton(onClick = onAllLanguages) { Text("All languages \u00b7 voices by language") }; }
        }
    }
    choosing?.let { lang ->
        val compat = compatible(lang)
        val saved = prefs.preferred(lang)
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text("${Locale.forLanguageTag(lang).displayLanguage} voice") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item {
                        Text(
                            if (saved == null) "\u2713 Automatic (recommended)" else "Automatic (recommended)",
                            Modifier.fillMaxWidth().clickable {
                                prefs.forget(lang); revision++; choosing = null
                            }.padding(12.dp),
                        )
                    }
                    if (compat.isEmpty()) item {
                        Text(
                            "No downloaded model has a voice for this language yet. Download one, then choose it here.",
                            Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    items(compat) { bank ->
                        Column {
                            bank.voices.forEach { voice ->
                                val isSaved = saved?.model == bank.model && saved.voice == voice
                                Text(
                                    (if (isSaved) "\u2713 " else "") +
                                        "${modelName(bank.model)} \u00b7 ${readerVoiceName(ctx, bank.model, voice)}",
                                    Modifier.fillMaxWidth().clickable {
                                        // remember() derives the language from the voice id;
                                        // compat only lists voices for this language.
                                        prefs.remember(bank.model, voice)
                                        prefs.setEnabled(lang, true)
                                        if (!auto) { prefs.automatic = true; auto = true }
                                        revision++; choosing = null
                                    }.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = null }) { Text("Close") } },
        )
    }
}
