package com.vitalsynth

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/* ═════════════════════════════════════════════════════════════════════
 *  WavetableEditorDialog.kt — traducción 1:1 de WavetableEditorView.swift
 *
 *  Pestañas TIME / AMP / PHASE · FRAMES 1/64/128/256 · SIN TRI SQ PULSE SAW ·
 *  CLEAR FLIP H FLIP V NORM DUP+ · KEY A · TIME/SPEC · BLEND · IMPORT ·
 *  COPY PASTE · APPLY · tira inferior de keyframes.
 *
 *  Diseño: jni_bridge.cpp solo necesita 2 funciones para esto
 *  (getWavetableFrameSamples / applyWavetableFrameSamples, ver jni_noise_wt_patch.txt).
 *  La tabla completa (N × 2048) se trae a Kotlin, se edita aquí (TIME, espectro por
 *  FFT, shapes, normalizar, duplicar, blend, expandir) y se empuja entera al motor
 *  en cada "commit" (APPLY, DONE, shapes, NORM, DUP+, BLEND, FRAMES).
 * ═════════════════════════════════════════════════════════════════════ */

internal const val WT_SIZE = 2048        // vital::WaveFrame::kWaveformSize
internal const val WT_DISPLAY = 256      // displaySize del editor (y del cache de OSC)
internal const val WT_HARMONICS = 64     // harmonicCount
internal const val WT_MAX_FRAMES = 256   // vital::kNumOscillatorWaveFrames

/** Scope de proceso: los commits al motor no se cancelan al cerrar el diálogo. */
internal val WtIoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val wtPushLock = Mutex()

// ───────────────────────── JNI (símbolos en jni_noise_wt_patch.txt) ─────────────────────────

object VitalNativeExt {
    init {
        try {
            System.loadLibrary("vital_jni")   // ya la carga VitalEngineWrapper.start(); cargarla 2 veces es inocuo
        } catch (_: Throwable) {
        }
    }

    external fun getWavetableFrameSamples(osc: Int): FloatArray?
    external fun applyWavetableFrameSamples(osc: Int, samples: FloatArray, numFrames: Int): Boolean
    external fun loadBuiltInNoise(type: Int): FloatArray?

    /** Tabla completa (N×2048) o null si el motor aún no arrancó / no hay tabla. */
    fun fetchTable(osc: Int): FloatArray? = try {
        getWavetableFrameSamples(osc)?.takeIf { it.size >= WT_SIZE }
    } catch (_: Throwable) {
        null
    }

    fun applyTable(osc: Int, flat: FloatArray, numFrames: Int): Boolean = try {
        applyWavetableFrameSamples(osc, flat, numFrames)
    } catch (_: Throwable) {
        false
    }

    /** Devuelve el display (256 pts) del sampler, o null si falló. */
    fun loadNoise(type: Int): FloatArray? = try {
        loadBuiltInNoise(type)
    } catch (_: Throwable) {
        null
    }
}

// ───────────────────────── DSP (FFT, shapes, ops de tabla) ─────────────────────────

private object WtDsp {

    fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2.0 * PI / len * (if (inverse) 1.0 else -1.0)
            val wr = cos(ang)
            val wi = sin(ang)
            val half = len / 2
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val vr = re[b] * cr - im[b] * ci
                    val vi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - vr
                    im[b] = im[a] - vi
                    re[a] = re[a] + vr
                    im[a] = im[a] + vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            for (i in 0 until n) {
                re[i] /= n
                im[i] /= n
            }
        }
    }

    /** Semiespectro (bins 0..n/2) → señal real, completando la simetría hermítica. */
    private fun halfSpectrumToTime(re: DoubleArray, im: DoubleArray): FloatArray {
        val n = re.size
        val half = n / 2
        im[0] = 0.0
        im[half] = 0.0
        for (k in 1 until half) {
            re[n - k] = re[k]
            im[n - k] = -im[k]
        }
        fft(re, im, true)
        return FloatArray(n) { re[it].toFloat() }
    }

    /** Amplitudes (|X|/N) y fases (arg/π) de los primeros [harmonics] armónicos (bin h+1). */
    fun spectrum(frame: FloatArray, harmonics: Int): Pair<FloatArray, FloatArray> {
        val n = frame.size
        val re = DoubleArray(n) { frame[it].toDouble() }
        val im = DoubleArray(n)
        fft(re, im, false)
        val amps = FloatArray(harmonics)
        val phs = FloatArray(harmonics)
        val count = min(harmonics, n / 2 - 1)
        for (h in 0 until count) {
            val r = re[h + 1]
            val i = im[h + 1]
            val mag = hypot(r, i)
            amps[h] = (mag / n).toFloat()
            phs[h] = if (mag > 1.0e-8) (atan2(i, r) / PI).toFloat() else 0f
        }
        return amps to phs
    }

    /** setFrameSpectrumAmplitudes: pisa los primeros armónicos, conserva el resto y no sube ganancia. */
    fun applySpectrum(frame: FloatArray, amps: FloatArray, phases: FloatArray): FloatArray {
        val n = frame.size
        val re = DoubleArray(n) { frame[it].toDouble() }
        val im = DoubleArray(n)
        fft(re, im, false)
        val maxH = min(min(amps.size, phases.size), n / 2 - 1)
        for (h in 0 until maxH) {
            val amp = max(0f, amps[h]).toDouble() * n
            val ph = phases[h].toDouble() * PI
            re[h + 1] = amp * cos(ph)
            im[h + 1] = amp * sin(ph)
        }
        val out = halfSpectrumToTime(re, im)
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        val norm = 1f / max(1f, peak)            // WaveFrame::normalize(false)
        for (i in out.indices) out[i] *= norm
        return out
    }

    /** NORM: quita DC y escala a pico 1 (removedDc + normalize(true)). */
    fun normalize(frame: FloatArray, removeDc: Boolean): FloatArray {
        val out = frame.copyOf()
        if (removeDc) {
            var mean = 0.0
            for (v in out) mean += v
            mean /= out.size
            for (i in out.indices) out[i] = (out[i] - mean).toFloat()
        }
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        val g = 1f / max(1.0e-7f, peak)
        for (i in out.indices) out[i] *= g
        return out
    }

    /** BLEND espectral: lerp de amplitud y de fase (camino corto) en los bins 0..n/2. */
    fun blendSpectral(a: FloatArray, b: FloatArray, t: Float): FloatArray {
        val n = a.size
        val half = n / 2
        val ar = DoubleArray(n) { a[it].toDouble() }
        val ai = DoubleArray(n)
        val br = DoubleArray(n) { b[it].toDouble() }
        val bi = DoubleArray(n)
        fft(ar, ai, false)
        fft(br, bi, false)
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (h in 0..half) {
            val ampA = hypot(ar[h], ai[h])
            val ampB = hypot(br[h], bi[h])
            val phA = if (ampA > 1.0e-8) atan2(ai[h], ar[h]) else 0.0
            val phB = if (ampB > 1.0e-8) atan2(bi[h], br[h]) else 0.0
            var d = phB - phA
            while (d > PI) d -= 2.0 * PI
            while (d < -PI) d += 2.0 * PI
            val amp = ampA + (ampB - ampA) * t
            val ph = phA + d * t
            re[h] = amp * cos(ph)
            im[h] = amp * sin(ph)
        }
        val out = halfSpectrumToTime(re, im)
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        val g = 1f / max(1.0e-7f, peak)          // normalize(true)
        for (i in out.indices) out[i] *= g
        return out
    }

    fun blendTime(a: FloatArray, b: FloatArray, t: Float): FloatArray =
        FloatArray(a.size) { a[it] * (1f - t) + b[it] * t }

    /** Formas predefinidas de vital::PredefinedWaveFrames (0 SIN · 2 TRI · 3 SQ · 4 PULSE · 5 SAW). */
    fun shape(shape: Int): FloatArray {
        val n = WT_SIZE
        val out = FloatArray(n)
        when (shape) {
            0 -> for (i in 0 until n) out[i] = sin(2.0 * PI * i / n).toFloat()
            2 -> {
                val sec = n / 4
                for (i in 0 until sec) {
                    val t = i / sec.toFloat()
                    out[i] = 1f - t
                    out[i + sec] = -t
                    out[i + 2 * sec] = t - 1f
                    out[i + 3 * sec] = t
                }
            }
            3 -> {
                val sec = n / 4
                for (i in 0 until sec) {
                    out[i] = 1f
                    out[i + sec] = -1f
                    out[i + 2 * sec] = -1f
                    out[i + 3 * sec] = 1f
                }
            }
            4 -> {
                val sec = n / 4
                for (i in 0 until sec) {
                    out[i + 3 * sec] = 1f
                    for (s in 0 until 3) out[i + s * sec] = -1f
                }
            }
            5 -> {
                val sec = n / 2
                for (i in 0 until sec) {
                    val t = i / sec.toFloat()
                    out[(i + n / 4) % n] = t - 1f
                    out[(i + sec + n / 4) % n] = t
                }
            }
        }
        return out
    }

    /** expandWavetableToFrames(interpolate = true). */
    fun expand(table: List<FloatArray>, target: Int): MutableList<FloatArray> {
        val oldN = table.size
        val t = target.coerceIn(1, WT_MAX_FRAMES)
        if (oldN == t) return table.map { it.copyOf() }.toMutableList()
        if (oldN == 1) return MutableList(t) { table[0].copyOf() }
        if (t == 1) return mutableListOf(table[0].copyOf())
        return MutableList(t) { f ->
            val pos = f.toFloat() * (oldN - 1) / (t - 1)
            val i0 = pos.toInt().coerceIn(0, oldN - 1)
            val i1 = min(oldN - 1, i0 + 1)
            val frac = pos - i0
            blendTime(table[i0], table[i1], frac)
        }
    }

    /** Mismo muestreo que downsample() del Swift. */
    fun downsample(full: FloatArray, size: Int = WT_DISPLAY): FloatArray {
        if (full.isEmpty()) return FloatArray(size)
        if (full.size == size) return full.copyOf()
        val out = FloatArray(size)
        for (i in 0 until size) {
            val idx = i * (full.size - 1) / max(size - 1, 1)
            out[i] = full[idx]
        }
        return out
    }

    /** Mismo remuestreo lineal que upsample() del Swift (→ 2048). */
    fun upsample(display: FloatArray): FloatArray {
        val target = WT_SIZE
        if (display.isEmpty()) return FloatArray(target)
        if (display.size == target) return display.copyOf()
        val out = FloatArray(target)
        val last = display.size - 1
        for (i in 0 until target) {
            val t = i.toFloat() * last / (target - 1)
            val i0 = t.toInt()
            val i1 = min(last, i0 + 1)
            val frac = t - i0
            out[i] = display[i0] * (1f - frac) + display[i1] * frac
        }
        return out
    }

    /** WAV PCM 8/16/24/32 o float32 → mono + sample rate (para IMPORT de audio). */
    fun parseWav(b: ByteArray): FloatArray? {
        fun u16(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
        if (b.size < 44) return null
        if (String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var pos = 12
        var fmtTag = 1
        var channels = 1
        var bits = 16
        var dataOff = -1
        var dataLen = 0
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val len = u32(pos + 4)
            val body = pos + 8
            if (id == "fmt " && body + 16 <= b.size) {
                fmtTag = u16(body)
                channels = max(1, u16(body + 2))
                bits = u16(body + 14)
                if (fmtTag == 0xFFFE && len >= 26 && body + 26 <= b.size) fmtTag = u16(body + 24)
            } else if (id == "data") {
                dataOff = body
                dataLen = min(len.takeIf { it >= 0 } ?: Int.MAX_VALUE, b.size - body)
                break
            }
            if (len < 0) break
            pos = body + len + (len and 1)
        }
        if (dataOff < 0 || dataLen <= 0) return null
        val bytesPer = bits / 8
        if (bytesPer <= 0) return null
        val frames = dataLen / (bytesPer * channels)
        if (frames <= 0) return null
        val out = FloatArray(frames)
        for (f in 0 until frames) {
            var acc = 0f
            for (c in 0 until channels) {
                val o = dataOff + (f * channels + c) * bytesPer
                val v: Float = when {
                    fmtTag == 3 && bits == 32 -> java.lang.Float.intBitsToFloat(u32(o))
                    bits == 8 -> ((b[o].toInt() and 0xFF) - 128) / 128f
                    bits == 16 -> (u16(o).toShort().toInt()) / 32768f
                    bits == 24 -> {
                        var x = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)
                        if (x and 0x800000 != 0) x = x or -0x1000000
                        x / 8388608f
                    }
                    bits == 32 -> u32(o) / 2147483648f
                    else -> 0f
                }
                acc += v
            }
            out[f] = acc / channels
        }
        return out
    }
}

// ───────────────────────── Estado del editor ─────────────────────────

private enum class WtMode(val title: String) { TIME("TIME"), AMP("AMP"), PHASE("PHASE") }

private val wtFramePresets = listOf(1, 64, 128, 256)
private val wtShapes = listOf("SIN" to 0, "TRI" to 2, "SQ" to 3, "PULSE" to 4, "SAW" to 5)

private class WtRef<T>(var v: T)

private class WtEditor(
    private val osc: Int,
    private val synth: SynthState,
) {
    var table: MutableList<FloatArray> = mutableListOf(FloatArray(WT_SIZE))
    var tableVersion by mutableIntStateOf(0)
    var numFrames by mutableIntStateOf(1)
    var frameIndex by mutableIntStateOf(0)
    var samples by mutableStateOf(FloatArray(WT_DISPLAY))
    var amplitudes by mutableStateOf(FloatArray(WT_HARMONICS))
    var phases by mutableStateOf(FloatArray(WT_HARMONICS))
    var clipboard by mutableStateOf<FloatArray?>(null)
    var dirty by mutableStateOf(false)
    var status by mutableStateOf("")
    var editMode by mutableStateOf(WtMode.TIME)
    var morphFrom by mutableStateOf<Int?>(null)
    var morphSpectral by mutableStateOf(false)

    val oscLabel: String get() = "OSC ${osc + 1}"
    private val frameParam: String get() = "osc_${osc + 1}_wave_frame"

    // ── Engine I/O ──

    suspend fun loadFromEngine(quiet: Boolean = false) {
        val flat = withContext(Dispatchers.Default) { VitalNativeExt.fetchTable(osc) }
        val n = if (flat == null) 1 else min(WT_MAX_FRAMES, max(1, flat.size / WT_SIZE))
        table = MutableList(n) { f ->
            if (flat != null) flat.copyOfRange(f * WT_SIZE, (f + 1) * WT_SIZE) else FloatArray(WT_SIZE)
        }
        numFrames = n
        val pos = synth.f(frameParam, 0f)
        frameIndex = if (n > 1) (pos * (n - 1)).roundToInt().coerceIn(0, n - 1) else 0
        reloadCurrentFrame()
        dirty = false
        tableVersion++
        if (!quiet) status = "Loaded $oscLabel"
    }

    fun reloadCurrentFrame() {
        val fr = table[frameIndex.coerceIn(0, table.size - 1)]
        samples = WtDsp.downsample(fr)
        val (a, p) = WtDsp.spectrum(fr, WT_HARMONICS)
        amplitudes = a
        phases = p
    }

    /** Commit de la tabla local completa al motor (en segundo plano, en orden). */
    private fun pushToEngine() {
        val n = table.size
        val flat = FloatArray(n * WT_SIZE)
        for (f in 0 until n) System.arraycopy(table[f], 0, flat, f * WT_SIZE, WT_SIZE)
        val o = osc
        WtIoScope.launch {
            wtPushLock.withLock { VitalNativeExt.applyTable(o, flat, n) }
            withContext(Dispatchers.Main) { WavetableCache.invalidate(o) }
        }
    }

    fun selectFrame(idx: Int) {
        val clamped = idx.coerceIn(0, numFrames - 1)
        if (clamped == frameIndex) return
        if (dirty) applyCurrent(commit = false)
        frameIndex = clamped
        reloadCurrentFrame()
        val position = if (numFrames > 1) clamped / (numFrames - 1f) else 0f
        synth.setF(frameParam, position, waveFrameRaw(position))
        dirty = false
    }

    fun applyCurrent(commit: Boolean) {
        val fi = frameIndex.coerceIn(0, table.size - 1)
        when (editMode) {
            WtMode.TIME -> table[fi] = WtDsp.upsample(samples)
            WtMode.AMP, WtMode.PHASE -> {
                table[fi] = WtDsp.applySpectrum(table[fi], amplitudes, phases)
                samples = WtDsp.downsample(table[fi])          // refresca la vista temporal
            }
        }
        tableVersion++
        if (commit) pushToEngine()
        dirty = false
    }

    fun switchMode(mode: WtMode) {
        if (dirty) applyCurrent(commit = false)
        editMode = mode
        reloadCurrentFrame()
    }

    // ── Toolbar ──

    fun expandTo(count: Int) {
        if (dirty) applyCurrent(commit = false)
        table = WtDsp.expand(table, count)
        numFrames = table.size
        frameIndex = min(frameIndex, numFrames - 1)
        reloadCurrentFrame()
        dirty = false
        tableVersion++
        status = "Table → $numFrames frames"
        pushToEngine()
    }

    fun injectShape(shape: Int) {
        table[frameIndex] = WtDsp.shape(shape)
        reloadCurrentFrame()
        dirty = false
        tableVersion++
        status = "Shape applied to frame $frameIndex"
        pushToEngine()
    }

    fun clearFrame() {
        when (editMode) {
            WtMode.TIME -> samples = FloatArray(WT_DISPLAY)
            WtMode.AMP -> amplitudes = FloatArray(WT_HARMONICS)
            WtMode.PHASE -> phases = FloatArray(WT_HARMONICS)
        }
        dirty = true
    }

    fun flipHorizontal() {
        if (editMode != WtMode.TIME) return
        samples = samples.reversedArray()
        dirty = true
    }

    fun flipVertical() {
        when (editMode) {
            WtMode.TIME -> samples = FloatArray(samples.size) { -samples[it] }
            WtMode.AMP -> Unit
            WtMode.PHASE -> phases = FloatArray(phases.size) { -phases[it] }
        }
        dirty = true
    }

    fun normalizeFrame() {
        if (dirty) applyCurrent(commit = false)
        table[frameIndex] = WtDsp.normalize(table[frameIndex], removeDc = true)
        reloadCurrentFrame()
        dirty = false
        tableVersion++
        status = "Normalized frame $frameIndex"
        pushToEngine()
    }

    fun duplicateToNext() {
        if (numFrames <= 1 || frameIndex >= numFrames - 1) {
            status = "Need a next frame (expand table first)"
            return
        }
        if (dirty) applyCurrent(commit = false)
        table[frameIndex + 1] = table[frameIndex].copyOf()
        tableVersion++
        pushToEngine()
        selectFrame(frameIndex + 1)
        status = "Duplicated → frame $frameIndex"
    }

    fun setKeyA() {
        morphFrom = frameIndex
        status = "Morph start → frame $frameIndex"
    }

    fun runMorph() {
        val a = morphFrom
        if (a == null) {
            status = "Set KEY A first, then move to end frame and BLEND"
            return
        }
        val b = frameIndex
        if (abs(b - a) < 2) {
            status = "Need ≥1 frame between A and B"
            return
        }
        if (dirty) applyCurrent(commit = false)
        val lo = min(a, b)
        val hi = max(a, b)
        val fa = table[lo]
        val fb = table[hi]
        for (f in lo + 1 until hi) {
            val t = (f - lo).toFloat() / (hi - lo)
            table[f] = if (morphSpectral) WtDsp.blendSpectral(fa, fb, t) else WtDsp.blendTime(fa, fb, t)
        }
        reloadCurrentFrame()
        tableVersion++
        status = "Blended $lo→$hi (${if (morphSpectral) "spectral" else "time"})"
        pushToEngine()
    }

    fun copyFrame() {
        clipboard = samples.copyOf()
        status = "Copied frame $frameIndex"
    }

    fun pasteFrame() {
        val clip = clipboard ?: return
        samples = clip.copyOf()
        dirty = true
        status = "Pasted → frame $frameIndex"
    }

    fun applyButton() {
        if (dirty) applyCurrent(commit = false)    // sin cambios pendientes no se re-muestrea el frame
        pushToEngine()
        status = "Applied to $oscLabel"
    }

    // ── IMPORT ──

    suspend fun importUri(ctx: Context, uri: Uri) {
        val name = withContext(Dispatchers.IO) { displayNameOf(ctx, uri) }.lowercase()
        if (name.endsWith(".wav") || name.endsWith(".wave")) {
            val mono = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { WtDsp.parseWav(it) }
                } catch (_: Throwable) {
                    null
                }
            }
            if (mono == null) {
                status = "Could not read audio file"
                return
            }
            val n = min(WT_MAX_FRAMES, max(1, mono.size / WT_SIZE))
            table = MutableList(n) { f ->
                val out = FloatArray(WT_SIZE)
                val start = f * WT_SIZE
                val avail = min(WT_SIZE, mono.size - start)
                if (avail > 0) System.arraycopy(mono, start, out, 0, avail)
                out
            }
            numFrames = n
            frameIndex = 0
            synth.setF(frameParam, 0f)
            reloadCurrentFrame()
            dirty = false
            tableVersion++
            pushToEngine()
            status = "Imported into $oscLabel"
        } else {
            // .vitaltable / .vital / .json: lo carga el motor (SynthEngine.loadWavetable copia y carga en un hilo).
            synth.engine.loadWavetable(osc, uri)
            delay(400)
            loadFromEngine(quiet = true)
            status = "Imported into $oscLabel"
            delay(1200)
            if (!dirty) loadFromEngine(quiet = true).also { status = "Imported into $oscLabel" }
            WavetableCache.invalidate(osc)
        }
    }

    private fun displayNameOf(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: (uri.lastPathSegment ?: "")
    } catch (_: Throwable) {
        uri.lastPathSegment ?: ""
    }
}

// ───────────────────────── UI ─────────────────────────

@Composable
fun WavetableEditorDialog(oscillatorIndex: Int, onDismiss: () -> Unit) {
    val synth = LocalSynth.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ed = remember(oscillatorIndex) { WtEditor(oscillatorIndex, synth) }

    LaunchedEffect(ed) { ed.loadFromEngine() }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { ed.importUri(ctx, uri) }
    }

    fun finish() {
        if (ed.dirty) ed.applyCurrent(commit = true)
        WavetableCache.invalidate(oscillatorIndex)
        onDismiss()
    }

    Dialog(
        onDismissRequest = { finish() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(VC.background)
                .windowInsetsPadding(WindowInsets.displayCutout)
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val canvasH = (maxHeight - 300.dp).coerceIn(110.dp, 260.dp)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    WtHeader(ed) { finish() }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(VC.panelEdge))
                    WtToolbar(ed) { importer.launch(arrayOf("*/*")) }
                    WtModeBar(ed)
                    WtCanvasArea(ed, Modifier.padding(10.dp).fillMaxWidth().height(canvasH))
                    WtFrameStrip(ed)
                    WtFooter(ed)
                }
            }
        }
    }
}

@Composable
private fun WtHeader(ed: WtEditor, onDone: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VC.headerBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt("WAVETABLE EDITOR", 14f, Color.White, FontWeight.Black)
            Txt(
                "${ed.oscLabel}  ·  Frame ${ed.frameIndex} / ${max(ed.numFrames - 1, 0)}",
                11f, VC.labelText, FontWeight.Medium,
            )
        }
        if (ed.dirty) {
            Txt(
                "EDITED", 9f, VC.gold,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(VC.widgetBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Txt(
            "DONE", 12f, VC.accent,
            modifier = Modifier
                .padding(start = 8.dp)
                .tap(onDone)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun WtBtn(
    text: String,
    active: Boolean = false,
    accent: Boolean = false,
    dim: Boolean = false,
    onClick: () -> Unit,
) {
    val hl = active || accent
    Txt(
        text, 10f,
        if (hl) Color.Black else VC.bodyText,
        FontWeight.Bold,
        align = TextAlign.Center,
        modifier = Modifier
            .alpha(if (dim) 0.4f else 1f)
            .clip(RoundedCornerShape(3.dp))
            .background(if (hl) VC.accent else VC.bodyHeading)
            .then(if (dim) Modifier else Modifier.tap(onClick))
            .padding(horizontal = if (accent) 12.dp else 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun WtDivider() {
    Box(Modifier.width(1.dp).height(18.dp).background(VC.panelEdge))
}

@Composable
private fun WtToolbar(ed: WtEditor, onImport: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VC.headerBg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt("FRAMES", 9f, VC.labelText)
        wtFramePresets.forEach { n ->
            WtBtn("$n", active = ed.numFrames == n) { ed.expandTo(n) }
        }

        WtDivider()

        wtShapes.forEach { (name, shape) ->
            WtBtn(name) { ed.injectShape(shape) }
        }

        WtDivider()

        WtBtn("CLEAR") { ed.clearFrame() }
        WtBtn("FLIP H") { ed.flipHorizontal() }
        WtBtn("FLIP V") { ed.flipVertical() }
        WtBtn("NORM") { ed.normalizeFrame() }
        WtBtn("DUP+") { ed.duplicateToNext() }

        WtDivider()

        val from = ed.morphFrom
        WtBtn(if (from == null) "KEY A" else "A:$from") { ed.setKeyA() }
        WtBtn(if (ed.morphSpectral) "SPEC" else "TIME", active = ed.morphSpectral) {
            ed.morphSpectral = !ed.morphSpectral
        }
        WtBtn("BLEND") { ed.runMorph() }

        WtDivider()

        WtBtn("IMPORT") { onImport() }

        WtDivider()

        WtBtn("COPY") { ed.copyFrame() }
        WtBtn("PASTE", dim = ed.clipboard == null) { ed.pasteFrame() }

        WtDivider()

        WtBtn("APPLY", accent = true) { ed.applyButton() }
    }
}

@Composable
private fun WtModeBar(ed: WtEditor) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VC.headerBg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WtMode.values().forEach { mode ->
            val sel = ed.editMode == mode
            Txt(
                mode.title, 10f,
                if (sel) Color.Black else VC.labelText,
                FontWeight.Bold,
                align = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (sel) VC.accent else VC.bodyHeading)
                    .tap { ed.switchMode(mode) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        Txt(
            when (ed.editMode) {
                WtMode.TIME -> "Draw waveform"
                WtMode.AMP -> "Drag harmonic amps"
                WtMode.PHASE -> "Drag harmonic phases"
            },
            10f, VC.labelText, FontWeight.Normal,
        )
    }
}

@Composable
private fun WtCanvasArea(ed: WtEditor, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .clip(shape)
            .background(VC.widgetBg)
            .border(1.dp, VC.panelEdge, shape)
    ) {
        when (ed.editMode) {
            WtMode.TIME -> WtDrawCanvas(
                samples = ed.samples,
                color = VC.accent,
                onSamples = { ed.samples = it; ed.dirty = true },
                modifier = Modifier.fillMaxSize(),
            )
            WtMode.AMP -> WtBarCanvas(
                values = ed.amplitudes,
                bipolar = false,
                color = VC.accent,
                onValues = { ed.amplitudes = it; ed.dirty = true },
                modifier = Modifier.fillMaxSize(),
            )
            WtMode.PHASE -> WtBarCanvas(
                values = ed.phases,
                bipolar = true,
                color = VC.gold,
                onValues = { ed.phases = it; ed.dirty = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun WtFrameStrip(ed: WtEditor) {
    val padPx = with(LocalDensity.current) { 8.dp.toPx() }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Txt("FRAME", 9f, VC.labelText)
            if (ed.numFrames > 1) {
                val maxIdx = ed.numFrames - 1
                Canvas(
                    Modifier
                        .weight(1f)
                        .height(26.dp)
                        .wtTouch { x, _, w, _, _ ->
                            val span = w - 2f * padPx
                            if (span > 1f) ed.selectFrame(((x - padPx) / span * maxIdx).roundToInt().coerceIn(0, maxIdx))
                        }
                ) {
                    val cy = size.height / 2f
                    val x0 = padPx
                    val x1 = size.width - padPx
                    val frac = ed.frameIndex / maxIdx.toFloat()
                    val xv = x0 + (x1 - x0) * frac
                    drawLine(VC.rotaryBorder, Offset(x0, cy), Offset(x1, cy), 3.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(VC.accent, Offset(x0, cy), Offset(xv, cy), 3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(VC.accent, 7.dp.toPx(), Offset(xv, cy))
                }
            } else {
                Txt("single frame", 10f, VC.labelText, FontWeight.Normal)
                Spacer(Modifier.weight(1f))
            }
            Txt(
                "${ed.frameIndex}", 11f, VC.accent, FontWeight.Bold, mono = true,
                align = TextAlign.End, modifier = Modifier.width(36.dp),
            )
        }

        val thumbs = remember(ed.tableVersion) { HashMap<Int, FloatArray>() }
        LazyRow(
            Modifier.fillMaxWidth().height(30.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(min(ed.numFrames, 64)) { i ->
                val data = if (i == ed.frameIndex) ed.samples
                else thumbs.getOrPut(i) { WtDsp.downsample(ed.table[min(i, ed.table.size - 1)]) }
                WtMiniFrame(
                    data, i == ed.frameIndex,
                    Modifier.size(44.dp, 28.dp).tap { ed.selectFrame(i) },
                )
            }
            if (ed.numFrames > 64) {
                item {
                    Txt("+${ed.numFrames - 64}", 9f, VC.labelText, FontWeight.Normal, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun WtFooter(ed: WtEditor) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VC.headerBg)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(
            if (ed.status.isEmpty()) "KEY A → end frame → BLEND · DUP+ · IMPORT · NORM" else ed.status,
            10f, VC.labelText, FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Txt("${ed.numFrames} frames", 10f, VC.labelText, FontWeight.Medium, mono = true)
    }
}

// ───────────────────────── Lienzos ─────────────────────────

/** Toque/arrastre sin umbral (DragGesture(minimumDistance: 0)); consume todo para que el scroll del padre no lo robe. */
private fun Modifier.wtTouch(onTouch: (x: Float, y: Float, w: Float, h: Float, first: Boolean) -> Unit): Modifier = composed {
    val cb by rememberUpdatedState(onTouch)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            cb(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat(), true)
            do {
                val event = awaitPointerEvent()
                var anyPressed = false
                event.changes.forEach { ch ->
                    if (ch.pressed) {
                        anyPressed = true
                        cb(ch.position.x, ch.position.y, size.width.toFloat(), size.height.toFloat(), false)
                        ch.consume()
                    }
                }
            } while (anyPressed)
        }
    }
}

@Composable
private fun WtDrawCanvas(
    samples: FloatArray,
    color: Color,
    onSamples: (FloatArray) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ref = remember { WtRef(samples) }
    ref.v = samples
    val last = remember { WtRef(-1) }

    Canvas(
        modifier.wtTouch { x, y, w, h, first ->
            val base = ref.v
            val n = base.size
            if (w <= 1f || h <= 1f || n < 2) return@wtTouch
            if (first) last.v = -1
            val xNorm = (x / w).coerceIn(0f, 1f)
            val yNorm = (1f - (y / h) * 2f).coerceIn(-1f, 1f)
            val idx = (xNorm * (n - 1)).roundToInt()
            val next = base.copyOf()
            // Relleno entre el punto previo y el actual del mismo trazo (el toque muestrea más ralo que el mouse).
            val from = last.v
            if (from in 0 until n && from != idx) {
                val yFrom = base[from]
                val step = if (idx > from) 1 else -1
                var i = from
                while (i != idx) {
                    val t = (i - from).toFloat() / (idx - from)
                    next[i] = yFrom + (yNorm - yFrom) * t
                    i += step
                }
            }
            next[idx] = yNorm
            if (idx > 0) next[idx - 1] = next[idx - 1] * 0.35f + yNorm * 0.65f
            if (idx + 1 < n) next[idx + 1] = next[idx + 1] * 0.35f + yNorm * 0.65f
            last.v = idx
            ref.v = next
            onSamples(next)
        }
    ) {
        val w = size.width
        val h = size.height
        val grid = Color.White.copy(alpha = 0.05f)
        for (t in listOf(0.25f, 0.5f, 0.75f)) {
            drawLine(grid, Offset(t * w, 0f), Offset(t * w, h), 1.dp.toPx())
            drawLine(grid, Offset(0f, t * h), Offset(w, t * h), 1.dp.toPx())
        }
        drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1.dp.toPx())

        val n = samples.size
        if (n < 2) return@Canvas
        val path = Path()
        for (i in 0 until n) {
            val px = i.toFloat() / (n - 1) * w
            val py = h * 0.5f - samples[i] * h * 0.42f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        val fill = Path()
        fill.addPath(path)
        fill.lineTo(w, h * 0.5f)
        fill.lineTo(0f, h * 0.5f)
        fill.close()
        drawPath(fill, color.copy(alpha = 0.18f))
        drawPath(path, color.copy(alpha = 0.25f), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, color.copy(alpha = 0.95f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun WtBarCanvas(
    values: FloatArray,
    bipolar: Boolean,
    color: Color,
    onValues: (FloatArray) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ref = remember { WtRef(values) }
    ref.v = values

    Canvas(
        modifier.wtTouch { x, y, w, h, _ ->
            val base = ref.v
            if (base.isEmpty() || w <= 1f || h <= 1f) return@wtTouch
            val idx = (x / w * base.size).toInt().coerceIn(0, base.size - 1)
            val next = base.copyOf()
            next[idx] = if (bipolar) (1f - (y / h) * 2f).coerceIn(-1f, 1f) else (1f - y / h).coerceIn(0f, 1f)
            ref.v = next
            onValues(next)
        }
    ) {
        val w = size.width
        val h = size.height
        val n = max(values.size, 1)
        val barW = w / n
        if (bipolar) {
            drawLine(Color.White.copy(alpha = 0.15f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1.dp.toPx())
        }
        for (i in values.indices) {
            val v = values[i]
            val bx = i * barW + barW * 0.15f
            val bw = max(1f, barW * 0.7f)
            if (bipolar) {
                val midY = h * 0.5f
                val yh = v * h * 0.42f
                drawRect(
                    color.copy(alpha = 0.85f),
                    topLeft = Offset(bx, midY - max(0f, yh)),
                    size = Size(bw, abs(yh) + 1f),
                )
            } else {
                val clamped = v.coerceIn(0f, 1f)
                val bh = clamped * h * 0.9f
                drawRect(
                    color.copy(alpha = 0.85f),
                    topLeft = Offset(bx, h - bh - 4f),
                    size = Size(bw, bh),
                )
            }
        }
    }
}

@Composable
private fun WtMiniFrame(samples: FloatArray, selected: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(3.dp)
    Canvas(
        modifier
            .clip(shape)
            .background(VC.widgetBg)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) VC.accent else VC.panelEdge, shape)
    ) {
        if (samples.size < 2) return@Canvas
        val path = Path()
        val n = samples.size
        val mid = size.height * 0.5f
        val amp = size.height * 0.4f
        for (i in 0 until n) {
            val px = i.toFloat() / (n - 1) * size.width
            val py = mid - samples[i] * amp
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(
            path,
            VC.accent.copy(alpha = if (selected) 1f else 0.55f),
            style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
