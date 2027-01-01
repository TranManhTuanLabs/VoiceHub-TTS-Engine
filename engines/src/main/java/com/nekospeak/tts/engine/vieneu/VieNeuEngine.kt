package com.nekospeak.tts.engine.vieneu

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.util.Log
import com.google.gson.JsonParser
import com.nekospeak.tts.data.EngineSettings
import com.nekospeak.tts.data.SynthesisDiagnostics
import com.nekospeak.tts.engine.OnnxSessions
import com.nekospeak.tts.engine.SynthesisRequest
import com.nekospeak.tts.engine.TtsAudioSink
import com.nekospeak.tts.engine.TtsEngine
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.zip.ZipFile
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// VieNeu Nano adapter: model downloads in-app on demand, never bundled.
// Pipeline mirrors the verified Mac/Windows flow: sea-g2p phonemize ->
// scalar vocab encode -> text_encoder -> duration_predictor ->
// 16-step Euler flow with CFG 3.0 in vector_estimator -> codec_decoder.
// Clone voice is planned for v1.1, so supportsVoiceCloning stays false.
class VieNeuEngine(
    private val context: Context,
    private val settings: EngineSettings,
    private val sessions: OnnxSessions,
) : TtsEngine {
    // Purpose: catalogue downloads land under filesDir/vieneu (ModelArtifacts).
    private val modelDir = File(context.filesDir, "vieneu")

    @Volatile private var ready = false
    @Volatile private var stopped = false

    // Purpose: parsed config.json fields the pipeline needs.
    private var vocab: Map<String, Long> = emptyMap()
    private var bosId = 0L
    private var eosId = 0L
    private var padId = 0L
    private var flowFps = 24000.0 / 256.0 / 6.0
    private var emotionTags: Map<String, String> = emptyMap()

    // Purpose: preset voices keyed by display name from voices_v3_nano.json.
    private var presets: Map<String, Preset> = emptyMap()
    private var defaultVoice = "Minh Quân"

    // Purpose: unconditional CFG constants from constants.npz.
    private var nullSpeaker = FloatArray(0)
    private var nullStyle = FloatArray(0)

    // Purpose: cached unconditional text context, computed once per load.
    private var nullContext: TensorData? = null

    // Purpose: one preset voice embedding pair.
    private class Preset(val speaker: FloatArray, val style: FloatArray)

    // Purpose: float tensor payload plus its shape, copied out of ORT.
    private class TensorData(val values: FloatArray, val shape: LongArray)

    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        if (ready) return@withContext true
        // Purpose: every graph and sidecar must be downloaded before loading.
        val required = listOf(
            "text_encoder.onnx", "duration_predictor.onnx", "vector_estimator.onnx",
            "codec_decoder.onnx", "config.json", "constants.npz",
            "voices_v3_nano.json", "sea_g2p.bin",
        )
        // Purpose: name the missing file(s); returning false alone hid why preview failed.
        val missing = required.filter { !File(modelDir, it).isFile }
        if (missing.isNotEmpty()) {
            val detail = "VieNeu initialize failed: missing required file(s) $missing in $modelDir"
            Log.e(TAG, detail)
            SynthesisDiagnostics.record("IllegalStateException: $detail")
            return@withContext false
        }
        // Purpose: track the step so a failure log names the file/graph that broke.
        var step = "parse config.json"
        runCatching {
            // Purpose: parse config, presets and constants once.
            parseConfig(File(modelDir, "config.json"))
            step = "parse voices_v3_nano.json"
            parsePresets(File(modelDir, "voices_v3_nano.json"))
            step = "read constants.npz null_spk.npy"
            nullSpeaker = readNpzFloats(File(modelDir, "constants.npz"), "null_spk.npy")
            step = "read constants.npz null_style.npy"
            nullStyle = readNpzFloats(File(modelDir, "constants.npz"), "null_style.npy")
            // Purpose: open the four graphs through the shared session pool.
            for (name in GRAPHS) {
                step = "open graph $name.onnx"
                sessions.getOrCreateSession("vieneu_$name", File(modelDir, "$name.onnx"), settings.cpuThreads)
            }
            // Purpose: open the sea-g2p dictionary through the JNI bridge.
            step = "open sea_g2p.bin via sea-g2p native library"
            check(SeaG2pNative.open(File(modelDir, "sea_g2p.bin").absolutePath)) {
                "sea-g2p native library unavailable for this ABI: " + SeaG2pNative.lastError()
            }
            ready = true
        }.onFailure {
            // Purpose: surface step + exception class/message, not a generic failure.
            Log.e(TAG, "VieNeu initialize failed at step: $step: ${it.javaClass.name}: ${it.message}", it)
            SynthesisDiagnostics.record("VieNeu initialize failed at step: $step", it)
        }
        ready
    }

    override suspend fun synthesize(request: SynthesisRequest, sink: TtsAudioSink) {
        check(ready || initialize()) {
            "VieNeu model not ready: ${SynthesisDiagnostics.lastError ?: "not downloaded yet; download VieNeu Nano first"}"
        }
        stopped = false
        withContext(Dispatchers.Default) {
            // Purpose: resolve the requested preset, falling back to default.
            val preset = presets[request.voice] ?: presets[defaultVoice]
                ?: presets.values.firstOrNull()
                ?: error("VieNeu preset voices missing from downloaded model")
            var first = true
            // Purpose: synthesize sentence chunks with 250 ms gaps.
            for (chunk in chunks(request.text)) {
                if (stopped || sink.isCancelled() || request.isCancelled()) break
                if (!first && !sink.onAudioAvailable(FloatArray(6000))) break
                first = false
                val phones = phonemize(chunk)
                val ids = encode(phones)
                val samples = infer(ids, preset)
                if (!sink.onAudioAvailable(samples)) break
            }
        }
    }

    // Purpose: phonemize with emotion cues split out, matching Mac/Windows.
    private fun phonemize(text: String): String {
        val cues = mapOf(
            "[cười]" to "<|emotion_1|>", "[chuckle]" to "<|emotion_1|>",
            "[thở dài]" to "<|emotion_2|>", "[sigh]" to "<|emotion_2|>",
            "[hắng giọng]" to "<|emotion_3|>", "[clear throat]" to "<|emotion_3|>",
        )
        val pattern = Regex("""(\[[^\]]+]|<\|emotion_\d+\|>)""")
        val parts = mutableListOf<String>()
        var last = 0
        // Purpose: split cue tags from plain text, keeping order.
        for (match in pattern.findAll(text)) {
            if (match.range.first > last) parts += text.substring(last, match.range.first)
            parts += match.value
            last = match.range.last + 1
        }
        if (last < text.length) parts += text.substring(last)

        val output = StringBuilder()
        // Purpose: join phonemized pieces with single spaces before words.
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val piece = cues[trimmed.lowercase()]
                ?: if (trimmed.startsWith("<|emotion_")) trimmed
                else SeaG2pNative.phonemize(part)
                    ?: error("VieNeu phonemize failed: ${SeaG2pNative.lastError()}")
            if (piece.isEmpty()) continue
            if (output.isNotEmpty() && piece.first() !in ".,!?;:…") output.append(' ')
            output.append(piece)
        }
        // Purpose: sentence-final punctuation, matching punc_norm behaviour.
        if (output.isNotEmpty() && output.last() !in ".,!?;:…") output.append('.')
        return output.toString()
    }

    // Purpose: phoneme string to vocab ids by Unicode scalar, OOV dropped.
    private fun encode(phones: String): LongArray {
        var text = phones
        // Purpose: apply config emotion-tag replacements before encoding.
        for ((tag, replacement) in emotionTags) text = text.replace(tag, replacement)
        val ids = mutableListOf(bosId)
        // Purpose: vocab keys are single scalars, so iterate code points.
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            vocab[String(Character.toChars(cp))]?.let { ids += it }
            i += Character.charCount(cp)
        }
        ids += eosId
        return ids.toLongArray()
    }

    // Purpose: run the four Nano graphs for one encoded chunk.
    private fun infer(ids: LongArray, preset: Preset): FloatArray {
        // Purpose: unconditional context is voice-independent, cache it.
        val nullCtx = nullContext ?: runText(longArrayOf(bosId, eosId), nullStyle)
            .also { nullContext = it }
        val ctx = runText(ids, preset.style)
        // Purpose: attention mask marks every non-pad id.
        val mask = BooleanArray(ids.size) { ids[it] != padId }

        // Purpose: duration predictor returns log-seconds.
        val duration = runGraph(
            "duration_predictor",
            mapOf(
                "ctx" to floatTensor(ctx.values, ctx.shape),
                "ctx_mask" to boolTensor(mask),
                "spk" to floatTensor(preset.speaker, longArrayOf(1, preset.speaker.size.toLong())),
            ),
        )
        check(duration.values.isNotEmpty()) { "duration predictor returned no value" }
        val seconds = exp(duration.values[0].toDouble()).coerceAtMost(15.0)
        val frames = (seconds * flowFps).roundToInt().coerceAtLeast(2)

        // Purpose: start the flow from deterministic Gaussian noise.
        val x = FloatArray(144 * frames)
        fillNoise(x)
        val nullMask = booleanArrayOf(true, true)
        // Purpose: 16 Euler steps, CFG combines conditional/unconditional.
        for (step in 0 until STEPS) {
            if (stopped) break
            val t = step.toFloat() / STEPS
            val velocity = runVelocity(x, frames, t, ctx, mask, preset.speaker, preset.style)
            val nullVelocity = runVelocity(
                x, frames, t, nullCtx, nullMask, nullSpeaker, nullStyle,
            )
            check(velocity.values.size == x.size && nullVelocity.values.size == x.size) {
                "vector estimator returned an unexpected shape"
            }
            // Purpose: guided Euler update in place.
            for (i in x.indices) {
                x[i] += (1f / STEPS) *
                    (nullVelocity.values[i] + CFG * (velocity.values[i] - nullVelocity.values[i]))
            }
        }

        // Purpose: codec decoder turns latents into 24 kHz waveform.
        val samples = runGraph(
            "codec_decoder",
            mapOf("x" to floatTensor(x, longArrayOf(1, 144, frames.toLong()))),
        ).values
        // Purpose: clamp to valid PCM float range.
        for (i in samples.indices) samples[i] = samples[i].coerceIn(-1f, 1f)
        return samples
    }

    // Purpose: run text_encoder for one id sequence and style.
    private fun runText(ids: LongArray, style: FloatArray): TensorData {
        check(style.size == 50 * 256) { "VieNeu style must contain 12800 values" }
        return runGraph(
            "text_encoder",
            mapOf(
                "ids" to longTensor(ids),
                "style" to floatTensor(style, longArrayOf(1, 50, 256)),
            ),
        )
    }

    // Purpose: run vector_estimator for one Euler/CFG branch.
    private fun runVelocity(
        x: FloatArray, frames: Int, t: Float, ctx: TensorData,
        mask: BooleanArray, speaker: FloatArray, style: FloatArray,
    ): TensorData = runGraph(
        "vector_estimator",
        mapOf(
            "x" to floatTensor(x, longArrayOf(1, 144, frames.toLong())),
            "t" to floatTensor(floatArrayOf(t), longArrayOf(1)),
            "ctx" to floatTensor(ctx.values, ctx.shape),
            "ctx_mask" to boolTensor(mask),
            "spk" to floatTensor(speaker, longArrayOf(1, speaker.size.toLong())),
            "style" to floatTensor(style, longArrayOf(1, 50, 256)),
        ),
    )

    // Purpose: run one graph, copy first float output out, close tensors.
    private fun runGraph(name: String, inputs: Map<String, OnnxTensor>): TensorData {
        val session = sessions.getSession("vieneu_$name")
            ?: sessions.getOrCreateSession("vieneu_$name", File(modelDir, "$name.onnx"), settings.cpuThreads)
        try {
            session.run(inputs).use { outputs ->
                val tensor = outputs[0] as OnnxTensor
                val shape = tensor.info.shape
                val buffer = tensor.floatBuffer
                val values = FloatArray(buffer.remaining())
                buffer.get(values)
                return TensorData(values, shape)
            }
        } finally {
            // Purpose: input tensors are caller-owned, always release them.
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    // Purpose: float tensor over a copied buffer with the given shape.
    private fun floatTensor(values: FloatArray, shape: LongArray): OnnxTensor =
        OnnxTensor.createTensor(sessions.getEnvironment(), FloatBuffer.wrap(values), shape)

    // Purpose: int64 ids tensor shaped [1, n].
    private fun longTensor(values: LongArray): OnnxTensor =
        OnnxTensor.createTensor(
            sessions.getEnvironment(), LongBuffer.wrap(values),
            longArrayOf(1, values.size.toLong()),
        )

    // Purpose: bool mask tensor shaped [1, n] via a byte buffer.
    private fun boolTensor(values: BooleanArray): OnnxTensor {
        val bytes = ByteArray(values.size) { if (values[it]) 1 else 0 }
        return OnnxTensor.createTensor(
            sessions.getEnvironment(), ByteBuffer.wrap(bytes),
            longArrayOf(1, values.size.toLong()), ai.onnxruntime.OnnxJavaType.BOOL,
        )
    }

    // Purpose: deterministic Box-Muller noise, matching Mac/Windows seed.
    private fun fillNoise(x: FloatArray) {
        var state = 1234L
        var i = 0
        while (i < x.size) {
            // Purpose: small LCG replaces platform Random; exact noise is free.
            state = state * 6364136223846793005L + 1442695040888963407L
            val u1 = 1.0 - ((state ushr 11).toDouble() / 9007199254740992.0)
            state = state * 6364136223846793005L + 1442695040888963407L
            val u2 = (state ushr 11).toDouble() / 9007199254740992.0
            val magnitude = sqrt(-2.0 * ln(u1))
            x[i] = (magnitude * cos(2.0 * Math.PI * u2)).toFloat()
            if (i + 1 < x.size) x[i + 1] = (magnitude * sin(2.0 * Math.PI * u2)).toFloat()
            i += 2
        }
    }

    // Purpose: parse config.json vocab and special ids.
    private fun parseConfig(file: File) {
        val root = JsonParser.parseString(file.readText()).asJsonObject
        // Purpose: vocab maps single-scalar strings to ids.
        vocab = root.getAsJsonObject("vocab").entrySet()
            .associate { it.key to it.value.asLong }
        bosId = root.get("bos_id").asLong
        eosId = root.get("eos_id").asLong
        padId = root.get("pad_id").asLong
        // Purpose: flow frame rate defaults to the Mac/Windows value.
        flowFps = root.get("flow_fps")?.takeIf { !it.isJsonNull }?.asDouble
            ?: (24000.0 / 256.0 / 6.0)
        emotionTags = root.getAsJsonObject("emotion_tags")?.entrySet()
            ?.associate { it.key to it.value.asString } ?: emptyMap()
    }

    // Purpose: parse preset speaker/style embeddings.
    private fun parsePresets(file: File) {
        val root = JsonParser.parseString(file.readText()).asJsonObject
        defaultVoice = root.get("default_voice")?.asString ?: defaultVoice
        // Purpose: style is 50x256 nested arrays, flattened row-major.
        presets = root.getAsJsonObject("presets").entrySet().associate { (name, element) ->
            val obj = element.asJsonObject
            val speaker = obj.getAsJsonArray("speaker_emb")
                .map { it.asFloat }.toFloatArray()
            val style = obj.getAsJsonArray("style")
                .flatMap { row -> row.asJsonArray.map { it.asFloat } }
                .toFloatArray()
            name to Preset(speaker, style)
        }
    }

    // Purpose: read one float32 .npy entry from constants.npz (a zip).
    private fun readNpzFloats(file: File, entry: String): FloatArray {
        ZipFile(file).use { zip ->
            val zipEntry = zip.getEntry(entry) ?: error("constants.npz entry $entry missing")
            val raw = zip.getInputStream(zipEntry).readBytes()
            // Purpose: .npy v1 header is 10 bytes plus a uint16 length.
            val header = 10 + (raw[8].toInt() and 0xFF) + ((raw[9].toInt() and 0xFF) shl 8)
            check(header < raw.size) { "constants.npz header invalid" }
            val count = (raw.size - header) / 4
            val buffer = ByteBuffer.wrap(raw, header, count * 4)
                .order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            return FloatArray(count).also { buffer.get(it) }
        }
    }

    // Purpose: split into <=60-character chunks (sentence/comma/space boundaries).
    private fun chunks(text: String): List<String> {
        val result = mutableListOf<String>()
        // Purpose: sentence split keeps prosody boundaries intact.
        val pieces = text.trim().split(Regex("""(?<=[.!?…])\s+"""))
            .map { it.trim() }.filter { it.isNotEmpty() }
        for (piece in pieces.ifEmpty { listOf(text.trim()) }) {
            var rest = piece
            // Purpose: cap chunks at 60 chars so the first chunk (silent until fully
            // synthesized) finishes sooner; prefer a sentence/comma boundary in the
            // second half of the window, else the last space, else a hard cut.
            while (rest.length > 60) {
                val window = rest.substring(0, 60)
                val punct = window.indices.lastOrNull {
                    window[it] in ".!?…;:," && rest[it + 1].isWhitespace()
                } ?: -1
                val cut = when {
                    punct >= 30 -> punct + 1
                    else -> window.lastIndexOf(' ').takeIf { it > 0 } ?: 60
                }
                result += rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) result += rest
        }
        return result
    }

    override fun getSampleRate(): Int = 24000

    // Purpose: preset display names once loaded, placeholder before that.
    override fun getVoices(): List<String> =
        presets.keys.toList().ifEmpty { listOf("vieneu_default") }

    override fun stop() { stopped = true }

    // Purpose: release graph sessions and the phonemizer handle.
    override fun release() {
        for (name in GRAPHS) sessions.releaseSession("vieneu_$name")
        SeaG2pNative.close()
        nullContext = null
        ready = false
    }

    override fun isInitialized(): Boolean = ready

    private companion object {
        const val TAG = "VieNeuEngine"
        const val STEPS = 16
        const val CFG = 3.0f
        val GRAPHS = listOf(
            "text_encoder", "duration_predictor", "vector_estimator", "codec_decoder",
        )
    }
}

// Purpose: FloatArray builder from a float list.
private fun List<Float>.toFloatArray(): FloatArray =
    FloatArray(size) { this[it] }
