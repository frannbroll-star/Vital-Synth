package com.vitalsynth

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hyperpop Warp + Noise page.
 *
 * IMPORTANT JNI bridge:
 * This page uses a tiny native bridge because the existing VitalNativeExt.loadBuiltInNoise()
 * only exposes WHITE/PINK/BROWN, while this bank loads arbitrary synthesized/imported FloatArrays.
 *
 * Add the following declaration to this file's companion JNI object (already declared below),
 * and append the matching JNI implementation to jni_bridge.cpp (after loadSampleFromSamples):
 *
 * extern "C" JNIEXPORT jboolean JNICALL
 * Java_com_vitalsynth_NoiseSamplerBridge_loadSamples(JNIEnv* env, jobject,
 *                                                    jfloatArray samples, jint sampleRate,
 *                                                    jstring sampleName) {
 *   CORE_OR(JNI_FALSE);
 *   if (!samples) return JNI_FALSE;
 *   std::vector<float> v = jToFloats(env, samples);
 *   if (v.empty()) return JNI_FALSE;
 *   for (float& x : v) if (!std::isfinite(x)) x = 0.0f;
 *   if (!c->loadSampleFromSamples(v.data(), (int)v.size(), sampleRate)) return JNI_FALSE;
 *   const char* n = env->GetStringUTFChars(sampleName, nullptr);
 *   if (n) {
 *     { std::lock_guard<std::mutex> lock(c->_lock);
 *       if (vital::Sample* smp = c->_engine->getSample()) smp->setName(n); }
 *     env->ReleaseStringUTFChars(sampleName, n);
 *   }
 *   return JNI_TRUE;
 * }
 *
 * It uses the same existing VitalCore::loadSampleFromSamples() route as the sampler JNI
 * already present in this project. No engine-side DSP or parameter API is replaced.
 */
private object NoiseSamplerBridge {
    init { try { System.loadLibrary("vital_jni") } catch (_: Throwable) {} }
    external fun loadSamples(samples: FloatArray, sampleRate: Int, sampleName: String): Boolean
}

private data class NoisePreset(val bank: String, val name: String, val kind: Int)

private val noisePresets = listOf(
    NoisePreset("DIGITAL", "White", 0),
    NoisePreset("DIGITAL", "Pink", 1),
    NoisePreset("DIGITAL", "Brown", 2),
    NoisePreset("DIGITAL", "BrightWhite", 3),
    NoisePreset("DIGITAL", "BitCrush", 4),
    NoisePreset("DIGITAL", "SampleHold", 5),
    NoisePreset("DIGITAL", "PulseGrit", 6),
    NoisePreset("DIGITAL", "CombFizz", 7),
    NoisePreset("ANALOG", "Air Can", 8),
    NoisePreset("ANALOG", "Tape Hiss", 9),
    NoisePreset("ANALOG", "AC Hum", 10),
    NoisePreset("ANALOG", "AlphaNz", 11),
    NoisePreset("ANALOG", "J60 Noise", 12),
    NoisePreset("ANALOG", "J106 ChorusNz", 13),
    NoisePreset("ANALOG", "MG White", 14),
    NoisePreset("ANALOG", "Vinyl Crackle", 15),
)

private fun warpModes(oscillator: Int) = listOf(
    "Sync", "Formant", "Quantize", "Bend", "Squeeze", "Pulse Width",
    "FM <- OSC ${if (oscillator == 1) 2 else 1}", "FM <- OSC 3", "FM <- SMP",
    "RM <- OSC ${if (oscillator == 1) 2 else 1}", "Phase Disperse"
)

private fun noiseBuffer(kind: Int, seconds: Int = 5, sampleRate: Int = 44100): FloatArray {
    val n = seconds * sampleRate
    val out = FloatArray(n)
    val rng = Random(0x51A7 + kind * 7919)
    var pink0 = 0f
    var pink1 = 0f
    var pink2 = 0f
    var brown = 0f
    var held = 0f
    var last = 0f
    var humPhase = 0.0
    var comb = FloatArray(97)
    var combPos = 0
    for (i in 0 until n) {
        val w = rng.nextFloat() * 2f - 1f
        val t = i.toFloat() / sampleRate
        val v = when (kind) {
            1 -> {
                pink0 = 0.99765f * pink0 + w * 0.099046f
                pink1 = 0.96300f * pink1 + w * 0.2965164f
                pink2 = 0.57000f * pink2 + w * 1.0526913f
                pink0 + pink1 + pink2 + w * 0.1848f
            }
            2 -> { brown = (brown + 0.025f * w) / 1.025f; brown * 3.8f }
            3 -> if (i % 2 == 0) w * 0.9f else last.also { last = w }
            4 -> ((w * 7f).toInt() / 7f)
            5 -> { if (i % 96 == 0) held = w; held }
            6 -> if ((i % 220) < 14) w else w * 0.12f
            7 -> {
                val delayed = comb[combPos]
                val x = w - delayed * 0.82f
                comb[combPos] = w
                combPos = (combPos + 1) % comb.size
                x
            }
            8 -> w * 0.45f + sin(2.0 * PI * 9200.0 * t).toFloat() * 0.06f
            9 -> {
                pink0 = 0.985f * pink0 + w * 0.12f
                pink0 + w * 0.06f
            }
            10 -> {
                humPhase += 2.0 * PI * 60.0 / sampleRate
                (sin(humPhase).toFloat() * 0.35f + sin(humPhase * 2.0).toFloat() * 0.12f + w * 0.08f)
            }
            11 -> {
                pink0 = 0.99765f * pink0 + w * 0.099f
                pink1 = 0.963f * pink1 + w * 0.296f
                (pink0 + pink1 + w * 0.18f) * 0.75f
            }
            12 -> {
                val hiss = w * 0.5f
                hiss + sin(2.0 * PI * 13700.0 * t).toFloat() * 0.08f
            }
            13 -> {
                val chorus = sin(2.0 * PI * (0.22 + 0.03 * sin(2.0 * PI * 0.3 * t)) * t).toFloat()
                w * 0.38f + chorus * 0.08f
            }
            14 -> {
                pink0 = 0.99765f * pink0 + w * 0.099f
                pink1 = 0.963f * pink1 + w * 0.296f
                pink2 = 0.57f * pink2 + w * 1.052f
                (pink0 + pink1 + pink2 + w * 0.1848f) * 0.9f
            }
            15 -> {
                val crack = if (rng.nextFloat() > 0.9988f) (rng.nextFloat() * 2f - 1f) else 0f
                w * 0.16f + crack
            }
            else -> w
        }
        out[i] = v
        last = w
    }
    var peak = 0f
    for (x in out) peak = max(peak, abs(x))
    val gain = if (peak > 0.00001f) 0.92f / peak else 1f
    for (i in out.indices) out[i] *= gain
    // Soft 30 ms equal-power wrap crossfade for stable looping.
    val xf = min(sampleRate * 30 / 1000, n / 8)
    for (i in 0 until xf) {
        val p = i.toFloat() / xf
        val a = (p * (PI / 2.0)).toFloat()
        out[i] = out[i] * sin(a) + out[n - xf + i] * kotlin.math.cos(a)
    }
    return out
}

private data class ParsedNoiseWav(val samples: FloatArray, val sampleRate: Int)

private fun parseWavMono(bytes: ByteArray): ParsedNoiseWav? {
    fun u16(o: Int) = (bytes[o].toInt() and 255) or ((bytes[o + 1].toInt() and 255) shl 8)
    fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
    if (bytes.size < 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
        String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
    var pos = 12
    var format = 1
    var channels = 1
    var sampleRate = 44100
    var bits = 16
    var dataOffset = -1
    var dataLength = 0
    while (pos + 8 <= bytes.size) {
        val id = String(bytes, pos, 4, Charsets.US_ASCII)
        val len = u32(pos + 4)
        val body = pos + 8
        if (id == "fmt " && body + 16 <= bytes.size) {
            format = u16(body)
            channels = max(1, u16(body + 2))
            sampleRate = u32(body + 4).coerceAtLeast(1)
            bits = u16(body + 14)
            if (format == 0xFFFE && len >= 26 && body + 26 <= bytes.size) format = u16(body + 24)
        } else if (id == "data") {
            dataOffset = body
            dataLength = min(len, bytes.size - body)
            break
        }
        if (len < 0) break
        pos = body + len + (len and 1)
    }
    if (dataOffset < 0 || dataLength <= 0) return null
    val bps = bits / 8
    if (bps <= 0) return null
    val frames = dataLength / (bps * channels)
    if (frames <= 0) return null
    val mono = FloatArray(frames) { f ->
        var sum = 0f
        for (c in 0 until channels) {
            val o = dataOffset + (f * channels + c) * bps
            val v = when {
                format == 3 && bits == 32 -> java.lang.Float.intBitsToFloat(u32(o))
                bits == 8 -> ((bytes[o].toInt() and 255) - 128) / 128f
                bits == 16 -> (u16(o).toShort().toInt()) / 32768f
                bits == 24 -> {
                    var x = (bytes[o].toInt() and 255) or ((bytes[o + 1].toInt() and 255) shl 8) or ((bytes[o + 2].toInt() and 255) shl 16)
                    if (x and 0x800000 != 0) x = x or -0x1000000
                    x / 8388608f
                }
                bits == 32 -> u32(o) / 2147483648f
                else -> 0f
            }
            sum += v
        }
        (sum / channels).coerceIn(-1f, 1f)
    }
    return ParsedNoiseWav(mono, sampleRate)
}

@Composable
fun HyperpopWarpAndNoiseTab() {
    val synth = LocalSynth.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var noiseIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("SMP READY") }
    LaunchedEffect(noiseIndex) {
        busy = true
        status = "SYNTHESIZING ${noisePresets[noiseIndex].name.uppercase()}…"
        val preset = noisePresets[noiseIndex]
        val data = withContext(Dispatchers.Default) { noiseBuffer(preset.kind) }
        // VitalEngineWrapper.start() inicia el core en un hilo; reintentar hasta que JNI lo vea listo.
        var ok = false
        repeat(24) {
            if (!ok) {
                ok = withContext(Dispatchers.Default) {
                    try { NoiseSamplerBridge.loadSamples(data, 44100, preset.name) } catch (_: Throwable) { false }
                }
                if (!ok) kotlinx.coroutines.delay(250)
            }
        }
        if (ok) {
            synth.sampleName = preset.name
            synth.sampleDisplay = FloatArray(256) { i -> data[(i * (data.size - 1) / 255).coerceIn(0, data.lastIndex)] }
            synth.setB("sample_on", true)
            synth.setB("sample_loop", true)
            status = "LOADED · ${data.size} SAMPLES"
        } else {
            status = "SAMPLE LOAD FAILED · CHECK JNI BRIDGE"
        }
        busy = false
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "IMPORTING WAV…"
                val data = withContext(Dispatchers.IO) {
                    try { context.contentResolver.openInputStream(uri)?.use { parseWavMono(it.readBytes()) } }
                    catch (_: Throwable) { null }
                }
                if (data == null) status = "UNSUPPORTED / INVALID WAV"
                else {
                    val samples = data.samples
                    var ok = false
                    repeat(12) {
                        if (!ok) {
                            ok = withContext(Dispatchers.Default) {
                                try { NoiseSamplerBridge.loadSamples(samples, data.sampleRate, "Imported WAV") } catch (_: Throwable) { false }
                            }
                            if (!ok) kotlinx.coroutines.delay(250)
                        }
                    }
                    if (ok) {
                        synth.sampleName = "Imported WAV"
                        synth.sampleDisplay = FloatArray(256) { i -> samples[(i * (samples.size - 1).coerceAtLeast(0) / 255).coerceIn(0, samples.lastIndex)] }
                        synth.setB("sample_on", true)
                        synth.setB("sample_loop", true)
                        status = "IMPORTED · ${samples.size} SAMPLES"
                    } else status = "NATIVE SAMPLE LOAD FAILED"
                }
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(VC.background).verticalScroll(rememberScrollState()).padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        WarpBlock()
        NoiseBlock(
            noiseIndex = noiseIndex,
            onNoiseIndex = { noiseIndex = it },
            busy = busy,
            status = status,
            onStatus = { status = it },
            onImport = { importer.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
        )
    }
}

@Composable
private fun WarpBlock() {
    val s = LocalSynth.current
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("SERUM WARP & FM", 12f, Color.White, FontWeight.Black, letterSpacing = 1.1f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WarpOscillator(1, Modifier.weight(1f))
                WarpOscillator(2, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("ENV 2 → FM 1", false, VC.accent, Modifier.weight(1f), size = 8f) {
                    s.setI("osc_1_distortion_type", 7) // Vital kFmOscillatorA = OSC 2 for OSC 1
                    s.setModAmount("env_2", "osc_1_distortion_amount", 0.65f)
                }
                Chip("LFO 1 → FM 1", false, VC.modTeal, Modifier.weight(1f), size = 8f) {
                    s.setI("osc_1_distortion_type", 7) // Vital kFmOscillatorA = OSC 2 for OSC 1
                    s.setModAmount("lfo_1", "osc_1_distortion_amount", 0.65f)
                }
            }
        }
    }
}

@Composable
private fun WarpOscillator(index: Int, modifier: Modifier = Modifier) {
    val s = LocalSynth.current
    val prefix = "osc_${index}_distortion"
    var expanded by remember { mutableStateOf(false) }
    val morphType = s.i("osc_${index}_spectral_morph_type", 0)
    val distortionType = s.i("${prefix}_type", 0)
    val selected = if (morphType == 9) 10 else (distortionType - 1).coerceIn(0, 9)
    val modes = warpModes(index)
    Column(modifier.background(VC.bodyHeading).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Txt("OSC $index", 10f, VC.accent, FontWeight.Bold)
        Box {
            Row(
                Modifier.fillMaxWidth().background(VC.widgetBg).tap { expanded = true }.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Txt(modes[selected], 9f, VC.bodyText, FontWeight.SemiBold)
                Txt("▾", 12f, VC.accent, FontWeight.Bold)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                modes.forEachIndexed { i, mode ->
                    DropdownMenuItem(
                        text = { Txt(mode, 10f, if (i == selected) VC.accent else VC.bodyText) },
                        onClick = {
                            if (i == 10) {
                                s.setI("${prefix}_type", 0)
                                s.setI("osc_${index}_spectral_morph_type", 9) // Vital Phase Disperse
                            } else {
                                s.setI("${prefix}_type", i + 1) // Vital enum: 0=None, 1=Sync…
                                s.setI("osc_${index}_spectral_morph_type", 0)
                            }
                            expanded = false
                        },
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            VitalKnob(
                "WARP", s.f("${prefix}_amount", 0f), { s.setF("${prefix}_amount", it) },
                size = 48.dp, color = VC.accent, modDestination = "${prefix}_amount", showsValue = true,
            )
            if (index == 1) VitalKnob(
                "SPREAD", s.f("osc_1_distortion_spread", 0.5f), { s.setF("osc_1_distortion_spread", it) },
                size = 48.dp, color = VC.gold, modDestination = "osc_1_distortion_spread", showsValue = true,
            )
        }
    }
}

@Composable
private fun NoiseBlock(
    noiseIndex: Int,
    onNoiseIndex: (Int) -> Unit,
    busy: Boolean,
    status: String,
    onStatus: (String) -> Unit,
    onImport: () -> Unit,
) {
    val s = LocalSynth.current
    val selected = noisePresets[noiseIndex.coerceIn(0, noisePresets.lastIndex)]
    var menu by remember { mutableStateOf(false) }

    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt("SERUM NOISE OSCILLATOR", 12f, Color.White, FontWeight.Black, letterSpacing = 1f)
                Spacer(Modifier.weight(1f))
                Txt(selected.bank, 8f, VC.gold, FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Chip("‹", false, VC.accent, size = 9f) { onNoiseIndex((noiseIndex - 1 + noisePresets.size) % noisePresets.size) }
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.fillMaxWidth().background(VC.widgetBg).tap { menu = true }.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(selected.name, 11f, Color.White, FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Txt("⌄", 12f, VC.accent)
                    }
                    DropdownMenu(
                        expanded = menu,
                        onDismissRequest = { menu = false },
                        modifier = Modifier.heightIn(max = 220.dp),
                    ) {
                        noisePresets.forEachIndexed { i, p ->
                            DropdownMenuItem(
                                text = { Txt("${p.bank}  ·  ${p.name}", 10f, if (i == noiseIndex) VC.accent else VC.bodyText) },
                                onClick = { onNoiseIndex(i); menu = false },
                            )
                        }
                    }
                }
                Chip("›", false, VC.accent, size = 9f) { onNoiseIndex((noiseIndex + 1) % noisePresets.size) }
                Chip("IMPORT .WAV", false, VC.gold, size = 8f) { onImport() }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                NoiseKnob("PHASE", "sample_phase", s.f("sample_phase", 0f), { s.setF("sample_phase", it) }, VC.accent)
                NoiseKnob("PITCH", "sample_transpose", ((s.f("sample_transpose", 0f) + 48f) / 96f).coerceIn(0f, 1f),
                    { s.setF("sample_transpose", it * 96f - 48f) }, VC.gold)
                NoiseKnob("FINE", "sample_tune", ((s.f("sample_tune", 0f) + 1f) / 2f).coerceIn(0f, 1f),
                    { s.setF("sample_tune", it * 2f - 1f) }, VC.modTeal)
                NoiseKnob("PAN", "sample_pan", s.f("sample_pan", 0.5f),
                    { s.setF("sample_pan", it, it * 2f - 1f) }, VC.accent)
                NoiseKnob("LEVEL", "sample_level", s.f("sample_level", 0.7071f), { s.setF("sample_level", it) }, VC.gold)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                NoiseToggle("LOOP", s.b("sample_loop", true), Modifier.weight(1f)) { s.setB("sample_loop", true) }
                NoiseToggle("ONE-SHOT", !s.b("sample_loop", true), Modifier.weight(1f)) { s.setB("sample_loop", false) }
                NoiseToggle("KEYTRACK", s.b("sample_keytrack", true), Modifier.weight(1f)) { s.setB("sample_keytrack", !s.b("sample_keytrack", true)) }
                NoiseToggle("RND PHASE", s.b("sample_random_phase", false), Modifier.weight(1f)) { s.setB("sample_random_phase", !s.b("sample_random_phase", false)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("ROUTE", 8f, VC.labelText, FontWeight.Bold)
                listOf("F1" to 0, "F2" to 1, "F1+2" to 2, "DIR" to 4).forEach { (label, route) ->
                    Chip(label, s.i("sample_destination", 0) == route, VC.accent, Modifier.weight(1f), size = 8f) {
                        s.setI("sample_destination", route)
                    }
                }
                Chip(if (s.b("sample_on")) "SMP ON" else "SMP OFF", s.b("sample_on"), VC.modTeal) {
                    s.setB("sample_on", !s.b("sample_on"))
                }
            }
            Txt(if (busy) "LOADING…" else status, 8f, VC.labelText, FontWeight.Medium)
        }
    }
}

@Composable
private fun NoiseKnob(label: String, destination: String, value: Float, onChange: (Float) -> Unit, color: Color) {
    VitalKnob(
        label, value.coerceIn(0f, 1f), onChange,
        size = 42.dp, color = color, modDestination = destination, showsValue = true,
    )
}

@Composable
private fun NoiseToggle(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Chip(label, selected, VC.accent, modifier, size = 7.5f, padH = 4.dp, padV = 6.dp, onClick = onClick)
}
