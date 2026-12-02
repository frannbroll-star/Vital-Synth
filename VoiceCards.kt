package com.vitalsynth

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/* ═════════════════════════════════════════════════════════════════════
 *  VoiceCards.kt — port 1:1 de VitalAU/VitalAUComponents.swift
 *
 *  CONTRATO CON EL MOTOR (SynthEngine.setParam):
 *    · Nombres = parámetros de Vital (osc_1_level, filter_1_cutoff, env_1_attack…).
 *    · Valor 0..1 normalizado, SALVO estos que se envían ya convertidos
 *      (igual que hace VitalAUViewModel en iOS):
 *        - filter_N_cutoff        → nota MIDI 15.51318 … 136
 *        - filter_N_keytrack      → -1 … 1
 *        - env_N_attack/decay/release → raw 0 … 2.37842 (tiempo = raw^4 s)
 *        - env_N_hold             → raw 0 … 1.41421
 *        - env_N_decay_power      → -6 … 6
 *        - lfo_N_frequency        → log2(Hz) = -7 … 9
 *        - osc_N_transpose / sample_transpose → semitonos enteros
 *        - osc_N_pan / sample_pan / osc_N_tune → -1 … 1
 *    · Enteros (modelo, tipo, destino, nº de voces, sync…) viajan como Float entero.
 * ═════════════════════════════════════════════════════════════════════ */

// ───────────────────────── Theme (VitalColors) ─────────────────────────

object VC {
    val background = Color(0xFF202326)
    val body = Color(0xFF34373A)
    val bodyHeading = Color(0xFF2C2F32)
    val widgetBg = Color(0xFF16181B)
    val headerBg = Color(0xFF1A1C1F)
    val panelEdge = Color.White.copy(alpha = 0.06f)
    val accent = Color(0xFFAA88FF)
    val accentDim = Color(0xFF6E7276)
    val modTeal = Color(0xFF1DE9B6)
    val gold = Color(0xFFFFB040)          // warmOrange: filtros / curvas doradas
    val bodyText = Color(0xFFDCDFDF)
    val labelText = Color(0xFF787C80)
    val rotaryBody = Color(0xFF222528)
    val rotaryBorder = Color(0xFF44474A)
    val powerOff = Color(0xFF484A4D)
    val modRing = Color(0xFF50E66E)
    val rec = Color(0xFFFF4B4B)
}

// ───────────────────────── State ─────────────────────────

val LocalSynth = staticCompositionLocalOf<SynthState> { error("SynthState not provided") }

class SynthState(val engine: SynthEngine) {
    private val values = mutableStateMapOf<String, Float>()

    var armedSource by mutableStateOf<String?>(null)
        private set
    var recording by mutableStateOf(false)
        private set
    var keysOn by mutableStateOf(true)
    var patchName by mutableStateOf("Init")

    /** El motor puede rellenarlo (buffer del sampler) para dibujar la onda SMP. */
    var sampleDisplay by mutableStateOf(FloatArray(0))

    /** Nombre del wavetable cargado por oscilador (vacío = forma básica). */
    val wavetableNames = mutableStateListOf("", "", "")

    /** La Activity lo asigna; abre el selector de archivos para el OSC (0..2). */
    var requestWavetable: ((Int) -> Unit)? = null

    fun f(name: String, def: Float = 0f): Float = values[name] ?: def
    fun i(name: String, def: Int = 0): Int = (values[name] ?: def.toFloat()).roundToInt()
    fun b(name: String, def: Boolean = false): Boolean = (values[name] ?: if (def) 1f else 0f) >= 0.5f

    /** [ui] es el valor del knob; [engineValue] lo que recibe el motor. */
    fun setF(name: String, ui: Float, engineValue: Float = ui) {
        values[name] = ui
        engine.setParam(name, engineValue)
    }

    fun setI(name: String, v: Int) {
        values[name] = v.toFloat()
        engine.setParam(name, v.toFloat())
    }

    fun setB(name: String, on: Boolean) {
        values[name] = if (on) 1f else 0f
        engine.setParam(name, if (on) 1f else 0f)
    }

    /** Solo UI (no llega al motor). */
    fun setUi(name: String, v: Float) {
        values[name] = v
    }

    fun arm(source: String) {
        armedSource = source
    }

    fun cancelArm() {
        armedSource = null
    }

    fun assignMod(destination: String) {
        val src = armedSource ?: return
        engine.connectModulation(src, destination)
        armedSource = null
    }

    fun toggleRecording() {
        if (!recording) {
            if (engine.startRecording()) recording = true
        } else {
            engine.stopRecording()
            recording = false
        }
    }

    fun resetToInit() {
        armedSource = null
        engine.resetToInit()
        patchName = "Init"
    }
}

// ───────────────────────── Small helpers ─────────────────────────

private const val TWO_PI = 6.2831855f

@Composable
fun Txt(
    text: String,
    size: Float = 8f,
    color: Color = VC.bodyText,
    weight: FontWeight = FontWeight.Bold,
    mono: Boolean = false,
    letterSpacing: Float = 0f,
    align: TextAlign = TextAlign.Unspecified,
    maxLines: Int = 1,
    modifier: Modifier = Modifier,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = weight,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            letterSpacing = letterSpacing.sp,
            textAlign = align,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

fun Modifier.tap(onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )
}

private fun Modifier.widget(): Modifier {
    val shape = RoundedCornerShape(3.dp)
    return this
        .clip(shape)
        .background(VC.widgetBg)
        .border(1.dp, Color.Black.copy(alpha = 0.45f), shape)
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier
            .clip(shape)
            .background(VC.body)
            .border(1.dp, VC.panelEdge, shape)
    ) { content() }
}

@Composable
fun KnobLabel(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Txt(
        text = text,
        size = 7f,
        color = Color(0xFFEBEBEB),
        weight = FontWeight.SemiBold,
        letterSpacing = 0.5f,
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF1C1C1C))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

@Composable
private fun KnobValue(text: String) {
    Txt(
        text = text,
        size = 8.5f,
        color = VC.bodyText.copy(alpha = 0.85f),
        weight = FontWeight.Medium,
        mono = true,
        modifier = Modifier.height(11.dp),
    )
}

@Composable
private fun ColHeader(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(VC.bodyHeading)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) { KnobLabel(text) }
}

@Composable
private fun VDivider() {
    Box(
        Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(Color.White.copy(alpha = 0.08f))
    )
}

/** dir: 0 ◀ · 1 ▶ · 2 ▲ · 3 ▼ */
@Composable
fun Chevron(dir: Int, color: Color, modifier: Modifier = Modifier, boxSize: Dp = 8.dp) {
    Canvas(modifier.size(boxSize)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path()
        when (dir) {
            0 -> { p.moveTo(w * 0.7f, h * 0.1f); p.lineTo(w * 0.3f, h * 0.5f); p.lineTo(w * 0.7f, h * 0.9f) }
            1 -> { p.moveTo(w * 0.3f, h * 0.1f); p.lineTo(w * 0.7f, h * 0.5f); p.lineTo(w * 0.3f, h * 0.9f) }
            2 -> { p.moveTo(w * 0.1f, h * 0.7f); p.lineTo(w * 0.5f, h * 0.3f); p.lineTo(w * 0.9f, h * 0.7f) }
            else -> { p.moveTo(w * 0.1f, h * 0.3f); p.lineTo(w * 0.5f, h * 0.7f); p.lineTo(w * 0.9f, h * 0.3f) }
        }
        drawPath(p, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    selectedBg: Color,
    modifier: Modifier = Modifier,
    size: Float = 8f,
    padH: Dp = 5.dp,
    padV: Dp = 4.dp,
    selectedText: Color = VC.rotaryBody,
    onClick: () -> Unit,
) {
    Txt(
        text = text,
        size = size,
        color = if (selected) selectedText else VC.labelText,
        align = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(if (selected) selectedBg else VC.bodyHeading)
            .tap(onClick)
            .padding(horizontal = padH, vertical = padV),
    )
}

@Composable
private fun PowerLed(on: Boolean, color: Color, onToggle: () -> Unit) {
    Box(
        Modifier
            .size(16.dp, 28.dp)
            .tap(onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (on) color else VC.powerOff)
        )
    }
}

@Composable
fun LinkButton(source: String, compact: Boolean = false) {
    val synth = LocalSynth.current
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(VC.modRing)
            .tap { synth.arm(source) }
            .then(if (compact) Modifier.size(18.dp) else Modifier.height(24.dp).padding(horizontal = 8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (compact) {
            Canvas(Modifier.size(10.dp)) {
                val w = this.size.width
                val h = this.size.height
                val sw = 1.4.dp.toPx()
                val r = CornerRadius(h * 0.22f)
                drawRoundRect(Color.Black, Offset(0f, h * 0.30f), androidx.compose.ui.geometry.Size(w * 0.62f, h * 0.40f), r, Stroke(sw))
                drawRoundRect(Color.Black, Offset(w * 0.38f, h * 0.30f), androidx.compose.ui.geometry.Size(w * 0.62f, h * 0.40f), r, Stroke(sw))
            }
        } else {
            Txt("LINK", 8f, Color.Black, FontWeight.Black)
        }
    }
}

// ───────────────────────── Knob ─────────────────────────

private fun knobText(v: Float, lo: Float, hi: Float, unit: String): String {
    if (lo == 0f && hi == 1f) return "${(v * 100f).roundToInt()}%"
    var real = lo + v * (hi - lo)
    val span = abs(hi - lo)
    val dec = if (span >= 100f) 0 else if (span >= 10f) 1 else 2
    if (abs(real) < 0.5f * 10f.pow(-dec)) real = 0f
    val body = String.format(Locale.US, if (lo < 0f) "%+.${dec}f" else "%.${dec}f", real)
    return if (unit.isEmpty()) body else "$body $unit"
}

fun percentLabel(v: Float): String = "${(v * 100f).roundToInt()} %"

@Composable
fun VitalKnob(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    color: Color = VC.accent,
    modDestination: String? = null,
    valueText: String? = null,
    minValue: Float = 0f,
    maxValue: Float = 1f,
    unit: String = "",
    showsValue: Boolean = false,
    compactValue: Boolean = false,
) {
    val synth = LocalSynth.current
    val density = LocalDensity.current.density
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)
    val latestDest by rememberUpdatedState(modDestination)
    val armed = synth.armedSource != null && modDestination != null
    val text = valueText ?: knobText(value, minValue, maxValue, unit)
    val v = value.coerceIn(0f, 1f)

    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(
            Modifier
                .size(size)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        val d = latestDest
                        if (d != null && synth.armedSource != null) synth.assignMod(d)
                    })
                }
                .pointerInput(Unit) {
                    var acc = 0f
                    detectVerticalDragGestures(
                        onDragStart = { acc = latestValue },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            acc = (acc - dy / (200f * density)).coerceIn(0f, 1f)
                            latestChange(acc)
                        },
                    )
                }
        ) {
            val sw = 3.dp.toPx()
            val w = this.size.width
            val arcTopLeft = Offset(sw / 2f, sw / 2f)
            val arcSize = androidx.compose.ui.geometry.Size(w - sw, w - sw)
            drawArc(VC.rotaryBorder, 135f, 270f, false, arcTopLeft, arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (v > 0f) {
                drawArc(color, 135f, 270f * v, false, arcTopLeft, arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            }
            val bodyR = w / 2f - 5.dp.toPx()
            drawCircle(VC.rotaryBody, bodyR)
            drawCircle(VC.rotaryBorder, bodyR, style = Stroke(1.dp.toPx()))
            val ang = ((v * 270f - 135f) * PI.toFloat() / 180f)
            val rr = w / 2f - 9.dp.toPx()
            drawCircle(
                Color.White,
                1.5.dp.toPx(),
                Offset(center.x + rr * sin(ang), center.y - rr * cos(ang)),
            )
            if (armed) drawCircle(VC.modRing, w / 2f - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        }
        if (showsValue && compactValue && label.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                KnobLabel(label)
                KnobValue(text)
            }
        } else {
            if (label.isNotEmpty()) KnobLabel(label)
            if (showsValue) KnobValue(text)
        }
    }
}

// ───────────────────────── Drawing helpers ─────────────────────────

private fun DrawScope.drawCurve(
    pts: List<Offset>,
    color: Color,
    fillAlpha: Float,
    fillBaseY: Float,
    mainW: Float = 1.5f,
    glowW: Float = 5f,
    glowAlpha: Float = 0.22f,
    mainAlpha: Float = 0.9f,
) {
    if (pts.size < 2) return
    val line = Path()
    pts.forEachIndexed { i, p -> if (i == 0) line.moveTo(p.x, p.y) else line.lineTo(p.x, p.y) }
    if (fillAlpha > 0f) {
        val fill = Path()
        pts.forEachIndexed { i, p -> if (i == 0) fill.moveTo(p.x, p.y) else fill.lineTo(p.x, p.y) }
        fill.lineTo(pts.last().x, fillBaseY)
        fill.lineTo(pts.first().x, fillBaseY)
        fill.close()
        drawPath(fill, color.copy(alpha = fillAlpha))
    }
    drawPath(line, color.copy(alpha = glowAlpha), style = Stroke(glowW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line, color.copy(alpha = mainAlpha), style = Stroke(mainW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Forma básica del oscilador (0 SAW · 1 SIN · 2 TRI · 3 SQ), como WavetableView. */
@Composable
fun WavetableView(waveShape: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.widget()) {
        val w = this.size.width
        val h = this.size.height
        val mid = h * 0.5f
        val amp = mid * 0.72f
        val steps = max(2, (w * 2).toInt())
        val pts = ArrayList<Offset>(steps + 1)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val phase = (t * 3f) % 1f
            val y = when (waveShape) {
                0 -> mid + (phase * 2f - 1f) * amp
                1 -> mid - sin(phase * TWO_PI) * amp
                2 -> mid - (if (phase < 0.5f) phase * 4f - 1f else 3f - phase * 4f) * amp
                else -> mid - (if (phase < 0.5f) 1f else -1f) * amp
            }
            pts.add(Offset(t * w, y))
        }
        drawCurve(pts, color, 0.18f, h, mainW = 1.5f, glowAlpha = 0.2f, mainAlpha = 0.9f)
    }
}

@Composable
fun SampleWaveformView(samples: FloatArray, active: Boolean, modifier: Modifier = Modifier) {
    val color = VC.accent
    Canvas(modifier.widget()) {
        val w = this.size.width
        val h = this.size.height
        val mid = h * 0.5f
        val amp = mid * 0.78f
        drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, mid), Offset(w, mid), 1.dp.toPx())
        if (samples.isEmpty()) {
            val steps = w.toInt().coerceAtLeast(2)
            val pts = ArrayList<Offset>(steps + 1)
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                val n = sin(t * 40f) * 0.08f + sin(t * 97f) * 0.04f
                pts.add(Offset(t * w, mid - n * amp))
            }
            drawCurve(pts, color, 0f, h, mainW = 1f, glowW = 1f, glowAlpha = 0f, mainAlpha = 0.25f)
            return@Canvas
        }
        val n = samples.size
        val cols = w.toInt().coerceAtLeast(2)
        val pts = ArrayList<Offset>(cols)
        for (i in 0 until cols) {
            val idx = min(n - 1, i * n / cols)
            pts.add(Offset(i.toFloat(), mid - samples[idx] * amp))
        }
        drawCurve(
            pts, color, if (active) 0.22f else 0.08f, mid,
            mainW = 1.4f, glowW = 4f,
            glowAlpha = if (active) 0.25f else 0.1f,
            mainAlpha = if (active) 0.95f else 0.4f,
        )
    }
}

@Composable
fun FilterCurveView(cutoff: Float, resonance: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.widget()) {
        val w = this.size.width
        val h = this.size.height
        for (t in listOf(0.25f, 0.5f, 0.75f)) {
            drawLine(Color.White.copy(alpha = 0.05f), Offset(t * w, 0f), Offset(t * w, h), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.05f), Offset(0f, t * h), Offset(w, t * h), 1.dp.toPx())
        }
        val steps = w.toInt().coerceAtLeast(2)
        val pts = ArrayList<Offset>(steps + 1)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val dist = t - cutoff
            val peak = resonance * 2.2f * exp(-dist * dist / 0.0025f)
            val roll = if (dist > 0f) -dist * 4.8f else 0f
            val gain = (0.5f + (roll + peak) / 3.5f).coerceIn(0f, 1f)
            pts.add(Offset(t * w, h * (1f - gain * 0.85f + 0.05f)))
        }
        drawCurve(pts, color, 0.45f, h)
        val cx = cutoff * w
        drawLine(
            color.copy(alpha = 0.35f), Offset(cx, 0f), Offset(cx, h), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
        )
    }
}

@Composable
fun EnvelopeShapeView(
    attack: Float, hold: Float, decay: Float, sustain: Float, release: Float,
    decayPower: Float, color: Color, modifier: Modifier = Modifier,
) {
    Canvas(modifier.widget()) {
        val w = this.size.width
        val h = this.size.height
        val pad = h * 0.1f
        val sustainHold = 0.18f
        val total = attack + hold + decay + release + sustainHold + 0.001f
        val xA = attack / total * w
        val xH = xA + hold / total * w
        val xD = xH + decay / total * w
        val xS = xD + sustainHold / total * w
        val xR = min(w, xS + release / total * w)
        val yT = pad
        val yB = h - pad
        val yS = yT + (yB - yT) * (1f - sustain)
        val pts = ArrayList<Offset>()
        pts.add(Offset(0f, yB)); pts.add(Offset(0f, yB))
        pts.add(Offset(xA, yT)); pts.add(Offset(xH, yT))
        val steps = 28
        for (k in 1..steps) {
            val t = k / steps.toFloat()
            val p = if (abs(decayPower) < 0.01f) t else (exp(decayPower * t) - 1f) / (exp(decayPower) - 1f)
            pts.add(Offset(xH + (xD - xH) * t, yT + (yS - yT) * p))
        }
        pts.add(Offset(xS, yS)); pts.add(Offset(xR, yB))
        drawCurve(pts, color, 0.12f, yB, mainW = 2f, glowAlpha = 0.25f, mainAlpha = 0.95f)
    }
}

/** Forma del LFO (códigos iOS: 1 TRI · 2 SQ · 3 SIN · 4 SAW). */
@Composable
fun LfoShapePreview(shape: Int, smooth: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.widget()) {
        val w = this.size.width
        val h = this.size.height
        val mid = h * 0.5f
        val amp = h * 0.36f
        for (t in listOf(0.25f, 0.5f, 0.75f)) {
            drawLine(Color.White.copy(alpha = 0.05f), Offset(t * w, 0f), Offset(t * w, h), 1.dp.toPx())
        }
        drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, mid), Offset(w, mid), 1.dp.toPx())
        val steps = max(2, w.toInt())
        val pts = ArrayList<Offset>(steps + 1)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val raw = when (shape) {
                2 -> if (t < 0.5f) 1f else -1f
                3 -> sin(t * TWO_PI)
                4 -> 2f * t - 1f
                else -> if (t < 0.5f) 4f * t - 1f else 3f - 4f * t
            }
            val vv = if (smooth && shape == 2) sin(t * TWO_PI).coerceIn(-1f, 1f) else raw
            pts.add(Offset(t * w, mid - vv * amp))
        }
        drawCurve(pts, color, 0.12f, mid, mainW = 1.6f)
    }
}

// ───────────────────────── Vertical title strip ─────────────────────────

@Composable
fun VitalVerticalTitle(
    title: String, isOn: Boolean, onToggle: () -> Unit,
    color: Color = VC.accent, compact: Boolean = false,
) {
    Column(
        Modifier
            .width(24.dp)
            .fillMaxHeight()
            .background(VC.bodyHeading),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .padding(top = if (compact) 4.dp else 6.dp)
                .size(20.dp, if (compact) 20.dp else 24.dp)
                .tap(onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(if (compact) 9.dp else 8.dp)
                    .clip(CircleShape)
                    .background(if (isOn) color else VC.powerOff)
            )
        }
        if (compact) Spacer(Modifier.height(4.dp)) else Spacer(Modifier.weight(1f))
        Box(Modifier.size(18.dp, if (compact) 36.dp else 72.dp), contentAlignment = Alignment.Center) {
            Txt(
                title, if (compact) 9f else 10f,
                if (isOn) VC.bodyText else VC.labelText,
                letterSpacing = 1.2f,
                modifier = Modifier.wrapContentSize(unbounded = true).rotate(-90f),
            )
        }
        if (!compact) Spacer(Modifier.weight(1f))
    }
}

// ───────────────────────── Oscillator section ─────────────────────────

private val waveNames = listOf("SAW", "SIN", "TRI", "SQ")
private val destNames = listOf("F1", "F2", "F1+2", "FX", "OUT")
private val spectralMorphNames = listOf(
    "NONE", "VOC", "FORM", "HARM", "INH", "SMEAR", "RAND", "LP", "HP", "DISP", "SHEP", "SKEW",
)

/** Mismo mapeo A/B que ProducersModule en iOS. */
private fun distortionNames(osc: Int): List<String> {
    val n = osc - 1
    val firstIdx = if (n == 0) 1 else 0
    val secondIdx = if (n == 1) 2 else firstIdx + 1
    val a = "OSC ${firstIdx + 1}"
    val b = "OSC ${secondIdx + 1}"
    return listOf(
        "NONE", "SYNC", "FORM", "QUANT", "BEND", "SQZ", "PULSE",
        "FM <- $a", "FM <- $b", "FM <- SMP",
        "RM <- $a", "RM <- $b", "RM <- SMP",
    )
}

@Composable
private fun TypeBrowser(names: List<String>, selected: Int, color: Color, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(VC.widgetBg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(16.dp, 28.dp).tap { onSelect(max(0, selected - 1)) },
            contentAlignment = Alignment.Center,
        ) { Chevron(0, VC.labelText) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Txt(names[min(selected, names.size - 1)], 8f, color, align = TextAlign.Center)
        }
        Box(
            Modifier.size(16.dp, 28.dp).tap { onSelect(min(names.size - 1, selected + 1)) },
            contentAlignment = Alignment.Center,
        ) { Chevron(1, VC.labelText) }
    }
}

@Composable
private fun SmallButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(2.dp))
            .background(VC.bodyHeading)
            .tap(onClick),
        contentAlignment = Alignment.Center,
    ) { Txt(text, 8f, VC.bodyText, mono = true) }
}

@Composable
fun OscillatorSection(n: Int) {
    val s = LocalSynth.current
    fun k(suffix: String) = "osc_${n}_$suffix"
    val isOn = s.b(k("on"), n == 1)
    val waveform = s.i(k("waveform"), 0)
    val semis = s.f(k("transpose"), 0f).roundToInt()
    val octText = if (semis != 0 && semis % 12 == 0) {
        val o = semis / 12
        if (o > 0) "(+$o oct)" else "($o oct)"
    } else " "
    val semiText = if (semis > 0) "+$semis st" else "$semis st"
    val wtName = s.wavetableNames[n - 1]
    val hScroll = rememberScrollState()

    fun setSemis(v: Int) {
        val c = v.coerceIn(-48, 48)
        if (c != s.f(k("transpose"), 0f).roundToInt()) s.setF(k("transpose"), c.toFloat())
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(VC.body)
            .border(1.dp, VC.panelEdge, RoundedCornerShape(5.dp))
    ) {
        VitalVerticalTitle("OSC $n", isOn, { s.setB(k("on"), !isOn) })

        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(hScroll)
        ) {
            // 1 · LEVEL / PAN + destino
            Column(Modifier.width(68.dp).fillMaxHeight()) {
                ColHeader("LEVEL / PAN")
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    VitalKnob(
                        "LEVEL", s.f(k("level"), 0.7071f), { s.setF(k("level"), it) },
                        size = 28.dp, modDestination = k("level"), showsValue = true, compactValue = true,
                    )
                    VitalKnob(
                        "PAN", s.f(k("pan"), 0.5f), { s.setF(k("pan"), it, it * 2f - 1f) },
                        size = 28.dp, modDestination = k("pan"),
                        minValue = -100f, maxValue = 100f, showsValue = true, compactValue = true,
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    val dest = s.i(k("destination"), 0)
                    destNames.forEachIndexed { idx, name ->
                        Txt(
                            name, 6f,
                            if (dest == idx) Color.Black else VC.labelText,
                            align = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .background(if (dest == idx) VC.accent else VC.bodyHeading)
                                .tap { s.setI(k("destination"), idx) }
                                .padding(vertical = 4.dp),
                        )
                    }
                }
            }

            // 2 · PITCH (transpose + tune)
            Column(Modifier.width(100.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                ColHeader("PITCH")
                Column(Modifier.padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    KnobLabel("TRANS")
                    val density = LocalDensity.current.density
                    val semisNow by rememberUpdatedState(semis)
                    Column(
                        Modifier
                            .width(90.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(VC.widgetBg)
                            .padding(vertical = 2.dp)
                            .pointerInput(Unit) {
                                var start = 0
                                var acc = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { start = semisNow; acc = 0f },
                                    onVerticalDrag = { change, dy ->
                                        change.consume()
                                        acc += dy
                                        setSemis(start + (-acc / (8f * density)).roundToInt())
                                    },
                                )
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val c = if (isOn) VC.accent else VC.labelText
                        Txt(semiText, 12f, c, mono = true)
                        Txt(octText, 8f, c, FontWeight.SemiBold, mono = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        SmallButton("-12", Modifier.size(22.dp)) { setSemis(semis - 12) }
                        SmallButton("-1", Modifier.size(22.dp)) { setSemis(semis - 1) }
                        SmallButton("+1", Modifier.size(22.dp)) { setSemis(semis + 1) }
                        SmallButton("+12", Modifier.size(22.dp)) { setSemis(semis + 12) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                VitalKnob(
                    "TUNE", s.f(k("tune"), 0.5f), { s.setF(k("tune"), it, it * 2f - 1f) },
                    size = 28.dp, modDestination = k("tune"),
                )
            }
            VDivider()

            // 3 · Wavetable
            Column(Modifier.width(260.dp).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().background(VC.bodyHeading), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp, 22.dp).tap { s.setI(k("waveform"), max(0, waveform - 1)) }, contentAlignment = Alignment.Center) {
                        Chevron(0, VC.labelText, boxSize = 9.dp)
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Txt(
                            if (wtName.isEmpty()) waveNames[min(waveform, waveNames.size - 1)] else wtName,
                            9f, VC.bodyText, FontWeight.SemiBold,
                        )
                    }
                    Box(Modifier.size(24.dp, 22.dp).tap { s.setI(k("waveform"), min(waveNames.size - 1, waveform + 1)) }, contentAlignment = Alignment.Center) {
                        Chevron(1, VC.labelText, boxSize = 9.dp)
                    }
                    if (s.requestWavetable != null) {
                        Txt(
                            "LOAD", 8f, VC.accent,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(VC.widgetBg)
                                .tap { s.requestWavetable?.invoke(n - 1) }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                Row(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WavetableView(
                        waveform, if (isOn) VC.accent else VC.accentDim,
                        Modifier.weight(1f).fillMaxHeight(),
                    )
                    VitalKnob(
                        "WT POS", s.f(k("wave_frame"), 0f), { s.setF(k("wave_frame"), it) },
                        size = 26.dp, color = VC.modTeal, modDestination = k("wave_frame"),
                    )
                }
            }
            VDivider()

            // 4 · Unison
            Column(Modifier.width(118.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                ColHeader("UNISON")
                val voices = s.i(k("unison_voices"), 1)
                Row(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(20.dp).clip(RoundedCornerShape(2.dp)).background(VC.bodyHeading)
                            .tap { s.setI(k("unison_voices"), max(1, voices - 1)) },
                        contentAlignment = Alignment.Center,
                    ) { Txt("−", 12f, VC.labelText, FontWeight.Normal) }
                    Txt("${voices}v", 10f, VC.bodyText, modifier = Modifier.width(28.dp), align = TextAlign.Center)
                    Box(
                        Modifier.size(20.dp).clip(RoundedCornerShape(2.dp)).background(VC.bodyHeading)
                            .tap { s.setI(k("unison_voices"), min(16, voices + 1)) },
                        contentAlignment = Alignment.Center,
                    ) { Txt("+", 12f, VC.labelText, FontWeight.Normal) }
                }
                Row(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    val det = s.f(k("unison_detune"), 0.25f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        VitalKnob("DETUNE", det, { s.setF(k("unison_detune"), it) }, size = 42.dp, modDestination = k("unison_detune"))
                        Txt(percentLabel(det), 8f, VC.accent, mono = true)
                    }
                    val bl = s.f(k("unison_blend"), 0.8f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        VitalKnob("BLEND", bl, { s.setF(k("unison_blend"), it) }, size = 30.dp, modDestination = k("unison_blend"))
                        Txt(percentLabel(bl), 8f, VC.accent, mono = true)
                    }
                }
            }
            VDivider()

            // 5 · Phase (+ DIRECT OUT en OSC 3)
            Column(Modifier.width(78.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                ColHeader("PHASE")
                Spacer(Modifier.height(14.dp))
                VitalKnob("PHASE", s.f(k("phase"), 0.5f), { s.setF(k("phase"), it) }, size = 48.dp, modDestination = k("phase"))
                Spacer(Modifier.weight(1f))
                if (n == 3) {
                    val direct = s.b("osc_3_direct_out")
                    Txt(
                        "DIRECT OUT", 8f,
                        if (direct) Color.Black else VC.labelText,
                        align = TextAlign.Center,
                        modifier = Modifier
                            .padding(horizontal = 5.dp)
                            .padding(bottom = 6.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (direct) VC.accent else VC.widgetBg)
                            .tap { s.setB("osc_3_direct_out", !direct) }
                            .padding(vertical = 6.dp),
                    )
                }
            }
            VDivider()

            // 6 · Spectral morph
            Column(Modifier.width(88.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                ColHeader("SPECTRAL")
                Spacer(Modifier.height(4.dp))
                TypeBrowser(spectralMorphNames, s.i(k("spectral_morph_type"), 0), VC.modTeal) {
                    s.setI(k("spectral_morph_type"), it)
                }
                Spacer(Modifier.height(4.dp))
                VitalKnob(
                    "AMT", s.f(k("spectral_morph_amount"), 0.5f), { s.setF(k("spectral_morph_amount"), it) },
                    size = 28.dp, color = VC.modTeal, modDestination = k("spectral_morph_amount"),
                )
            }
            VDivider()

            // 7 · Distortion
            Column(Modifier.width(88.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                ColHeader("DISTORT")
                Spacer(Modifier.height(4.dp))
                TypeBrowser(distortionNames(n), s.i(k("distortion_type"), 0), VC.gold) {
                    s.setI(k("distortion_type"), it)
                }
                Spacer(Modifier.height(4.dp))
                val amt = s.f(k("distortion_amount"), 0.5f)
                VitalKnob(
                    "AMT", amt, { s.setF(k("distortion_amount"), it) },
                    size = 28.dp, color = VC.gold, modDestination = k("distortion_amount"),
                    valueText = percentLabel(amt),
                )
                Txt(percentLabel(amt), 8f, VC.gold, mono = true)
            }
        }
    }
}

// ───────────────────────── Sample section ─────────────────────────

@Composable
fun SampleSection() {
    val s = LocalSynth.current
    val on = s.b("sample_on")
    val loop = s.b("sample_loop", true)
    val trans = s.f("sample_transpose", 0f).roundToInt()
    val density = LocalDensity.current.density
    val transNow by rememberUpdatedState(trans)

    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(92.dp)) {
            VitalVerticalTitle("SMP", on, { s.setB("sample_on", !on) }, compact = true)
            SampleWaveformView(
                s.sampleDisplay, on,
                Modifier
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .width(220.dp)
                    .fillMaxHeight(),
            )
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VitalKnob(
                    "LEVEL", s.f("sample_level", 0.7071f), { s.setF("sample_level", it) },
                    size = 36.dp, modDestination = "sample_level", showsValue = true,
                )
                VitalKnob(
                    "PAN", s.f("sample_pan", 0.5f), { s.setF("sample_pan", it, it * 2f - 1f) },
                    size = 36.dp, modDestination = "sample_pan",
                    minValue = -100f, maxValue = 100f, showsValue = true,
                )
                Txt(
                    "LOOP", 9f, if (loop) Color(0xFFEBEBEB) else VC.labelText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (loop) VC.accent.copy(alpha = 0.85f) else Color(0xFF1C1C1C))
                        .tap { s.setB("sample_loop", !loop) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.pointerInput(Unit) {
                        var start = 0
                        var acc = 0f
                        detectVerticalDragGestures(
                            onDragStart = { start = transNow; acc = 0f },
                            onVerticalDrag = { change, dy ->
                                change.consume()
                                acc += dy
                                val v = (start + (-acc / (8f * density)).roundToInt()).coerceIn(-48, 48)
                                s.setF("sample_transpose", v.toFloat())
                            },
                        )
                    },
                ) {
                    KnobLabel("TRANS")
                    Txt(
                        "$trans", 11f, VC.bodyText, mono = true,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(VC.widgetBg)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

// ───────────────────────── Filter section ─────────────────────────

enum class FilterSlope(val title: String, val style: Int, val presetBlend: Float, val cutoffOffset: Float) {
    LOW6("Low 6", 0, 0.35f, 0f),
    LOW12("Low 12", 0, 0f, 0f),
    LOW18("Low 18", 1, 0f, 2.5f),
    LOW24("Low 24", 1, 0f, 0f),
    NOTCH("Notch", 2, 1f, 0f),
    BAND("Band", 4, 0f, 0f),
}

private const val CUTOFF_MIN_NOTE = 15.51318f
private const val CUTOFF_MAX_NOTE = 136.0f
private val filterModelNames = listOf("ANL", "DIR", "LAD", "DIG", "DIO", "FMT", "CMB", "PHS")

private fun cutoffNote(knob: Float): Float = CUTOFF_MIN_NOTE + knob.coerceIn(0f, 1f) * (CUTOFF_MAX_NOTE - CUTOFF_MIN_NOTE)

private fun engineCutoff(knob: Float, slope: FilterSlope): Float =
    (cutoffNote(knob) + slope.cutoffOffset).coerceIn(CUTOFF_MIN_NOTE, CUTOFF_MAX_NOTE)

private fun cutoffLabel(knob: Float): String {
    val hz = (440.0 * 2.0.pow((cutoffNote(knob) - 69.0) / 12.0)).coerceIn(20.0, 20000.0)
    return if (hz < 999.5) "${hz.roundToInt()} Hz" else String.format(Locale.US, "%.1f kHz", hz / 1000.0)
}

@Composable
fun FilterSection(n: Int, modifier: Modifier = Modifier) {
    val s = LocalSynth.current
    fun k(suffix: String) = "filter_${n}_$suffix"
    val on = s.b(k("on"))
    val cutoff = s.f(k("cutoff"), 0.75f)
    val res = s.f(k("resonance"), 0.10f)
    val drive = s.f(k("drive"), 0f)
    val blend = s.f(k("blend"), 0f)
    val keytrack = s.f(k("keytrack"), 0.5f)
    val model = s.i(k("model"), 0)
    val slope = FilterSlope.values()[s.i(k("slope_ui"), FilterSlope.LOW12.ordinal).coerceIn(0, FilterSlope.values().size - 1)]

    fun selectSlope(item: FilterSlope) {
        s.setUi(k("slope_ui"), item.ordinal.toFloat())
        s.setI(k("style"), item.style)
        s.setF(k("blend"), item.presetBlend)
        s.engine.setParam(k("cutoff"), engineCutoff(s.f(k("cutoff"), 0.75f), item))
    }

    Panel(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            // Cabecera: LED + título + modelos
            Row(
                Modifier.fillMaxWidth().background(VC.bodyHeading).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PowerLed(on, VC.gold) { s.setB(k("on"), !on) }
                Txt("FILTER $n", 10f, VC.bodyText, letterSpacing = 1.2f)
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    filterModelNames.forEachIndexed { idx, name ->
                        Chip(name, model == idx, VC.gold, size = 7f, padH = 4.dp, padV = 3.dp) { s.setI(k("model"), idx) }
                    }
                }
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                // Slope selector  ‹ Low 6 | Low 12 | … | Band ›
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).background(VC.widgetBg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val all = FilterSlope.values()
                    Box(
                        Modifier.size(18.dp, 20.dp).tap { selectSlope(all[(slope.ordinal - 1 + all.size) % all.size]) },
                        contentAlignment = Alignment.Center,
                    ) { Chevron(0, VC.labelText) }
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        all.forEach { item ->
                            Chip(item.title, slope == item, VC.gold, padH = 5.dp, padV = 4.dp) { selectSlope(item) }
                        }
                    }
                    Box(
                        Modifier.size(18.dp, 20.dp).tap { selectSlope(all[(slope.ordinal + 1) % all.size]) },
                        contentAlignment = Alignment.Center,
                    ) { Chevron(1, VC.labelText) }
                }

                // Curva dorada
                FilterCurveView(
                    cutoff, res, VC.gold,
                    Modifier.fillMaxWidth().height(60.dp).alpha(if (on) 1f else 0.45f),
                )

                // Knobs con lectura numérica
                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    FilterKnob("CUTOFF", cutoff, cutoffLabel(cutoff), k("cutoff")) {
                        s.setF(k("cutoff"), it, engineCutoff(it, slope))
                    }
                    FilterKnob("RES", res, percentLabel(res), k("resonance")) { s.setF(k("resonance"), it) }
                    FilterKnob("DRIVE", drive, percentLabel(drive), k("drive")) { s.setF(k("drive"), it) }
                    FilterKnob("BLEND", blend, percentLabel(blend), k("blend")) { s.setF(k("blend"), it) }
                    FilterKnob("KEYTRK", keytrack, percentLabel(keytrack * 2f - 1f), k("keytrack")) {
                        s.setF(k("keytrack"), it, it * 2f - 1f)
                    }
                }

                // Entradas O1 O2 O3 SMP (+ F1 en el filtro 2)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    val inputs = buildList {
                        add("O1" to "filter_${n}_osc1_input")
                        add("O2" to "filter_${n}_osc2_input")
                        add("O3" to "filter_${n}_osc3_input")
                        add("SMP" to "filter_${n}_sample_input")
                        if (n == 2) add("F1" to "filter_2_filter_input")
                    }
                    inputs.forEach { (label, key) ->
                        val isOn = s.b(key)
                        Txt(
                            label, 8f,
                            if (isOn) VC.rotaryBody else VC.labelText,
                            align = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (isOn) VC.gold else VC.bodyHeading)
                                .tap { s.setB(key, !isOn) }
                                .padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterKnob(label: String, value: Float, readout: String, dest: String, onChange: (Float) -> Unit) {
    Column(
        Modifier.width(44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        VitalKnob(label, value, onChange, size = 32.dp, color = VC.gold, modDestination = dest, valueText = readout)
        Txt(readout, 8f, VC.bodyText, mono = true)
    }
}

// ───────────────────────── Macros + Pitch/Mod (columna izquierda) ─────────────────────────

@Composable
fun WheelControl(
    label: String, value: Float, onChange: (Float) -> Unit,
    springReturn: Boolean, color: Color, modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onChange)

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Txt(label, 7f, VC.labelText, letterSpacing = 0.5f)
        Canvas(
            Modifier
                .width(48.dp)
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0F0F0F))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                .pointerInput(Unit) {
                    var acc = 0f
                    detectVerticalDragGestures(
                        onDragStart = { acc = latestValue },
                        onDragEnd = {
                            if (springReturn) {
                                scope.launch {
                                    animate(
                                        initialValue = latestValue, targetValue = 0.5f,
                                        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
                                    ) { v, _ -> latestChange(v.coerceIn(0f, 1f)) }
                                }
                            }
                        },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            acc = (acc - dy / (160f * density)).coerceIn(0f, 1f)
                            latestChange(acc)
                        },
                    )
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val v = value.coerceIn(0f, 1f)
            val inset = 4.dp.toPx()
            val bodyW = w - inset * 2f
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color(0xFF1A1A1A), Color(0xFF525252), Color(0xFF383838), Color(0xFF1A1A1A))),
                Offset(inset, inset), androidx.compose.ui.geometry.Size(bodyW, h - inset * 2f), CornerRadius(5.dp.toPx()),
            )
            // Estrías que se desplazan con el valor
            val spacing = 7.dp.toPx()
            val offset = (v * spacing * 2f) % spacing
            var y = -offset
            while (y < h) {
                if (y > inset && y < h - inset) {
                    drawLine(Color.White.copy(alpha = 0.10f), Offset(inset + 2.dp.toPx(), y), Offset(w - inset - 2.dp.toPx(), y), 1.dp.toPx())
                }
                y += spacing
            }
            // Relleno de valor
            val fillH = max(2.dp.toPx(), (h - inset * 2f) * v)
            drawRect(color.copy(alpha = 0.30f), Offset(inset, h - inset - fillH), androidx.compose.ui.geometry.Size(bodyW, fillH))
            // Agarre
            val thumbH = 8.dp.toPx()
            val travel = h - inset * 2f - thumbH
            val ty = inset + (1f - v) * travel
            drawRoundRect(color.copy(alpha = 0.9f), Offset(inset, ty), androidx.compose.ui.geometry.Size(bodyW, thumbH), CornerRadius(thumbH / 2f))
        }
    }
}

@Composable
fun MacrosColumn() {
    val s = LocalSynth.current
    Column(
        Modifier
            .width(64.dp)
            .fillMaxHeight()
            .background(VC.headerBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Txt("MACRO", 7f, VC.labelText, letterSpacing = 0.6f)
        Spacer(Modifier.height(4.dp))
        for (i in 0 until 4) {
            if (i > 0) Spacer(Modifier.height(14.dp))
            val key = "macro_control_${i + 1}"
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box {
                    VitalKnob("", s.f(key, 0f), { s.setF(key, it) }, size = 34.dp, color = VC.modTeal)
                    Box(Modifier.align(Alignment.TopEnd).padding(start = 22.dp)) { LinkButton(key, compact = true) }
                }
                Txt(
                    "MACRO ${i + 1}", 7f, VC.bodyText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(VC.bodyHeading)
                        .tap { s.arm(key) }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        var pitch by remember { mutableFloatStateOf(0.5f) }
        var mod by remember { mutableFloatStateOf(0f) }
        WheelControl("PITCH", pitch, { pitch = it; s.engine.pitchBend(it) }, true, VC.gold, Modifier.height(90.dp))
        Spacer(Modifier.height(4.dp))
        WheelControl("MOD", mod, { mod = it; s.engine.modWheel(it) }, false, VC.modTeal, Modifier.height(90.dp))
        Spacer(Modifier.height(8.dp))
    }
}

// ───────────────────────── Columna derecha: ENV / LFO / RND ─────────────────────────

private const val ENV_TIME_MAX = 2.37842f
private const val ENV_HOLD_MAX = 1.4142135f
private val randomStyleNames = listOf("PERLIN", "S&H", "SMOOTH", "WALK")
private val tempoNames = listOf(
    "FRZ", "32/1", "16/1", "8/1", "4/1", "2/1", "1/1", "1/2", "1/4", "1/8", "1/16", "1/32", "1/64",
)
private val lfoTargetNames = listOf(
    "F1 CUT", "F2 CUT", "O1 VOL", "O2 VOL", "O3 VOL", "O1 FRAME", "O2 FRAME", "O3 FRAME",
    "MASTER", "REVERB", "DELAY",
)

private fun envTimeText(knob: Float, maxRaw: Float): String {
    val sec = (knob * maxRaw).toDouble().pow(4.0)
    if (sec < 1.0) return "${(sec * 1000.0).roundToInt()} ms"
    return if (sec < 10.0) String.format(Locale.US, "%.2f s", sec) else String.format(Locale.US, "%.1f s", sec)
}

private fun lfoHzText(knob: Float): String {
    val hz = 2.0.pow(knob.toDouble() * 16.0 - 7.0)
    return when {
        hz < 1.0 -> String.format(Locale.US, "%.3f Hz", hz)
        hz < 10.0 -> String.format(Locale.US, "%.2f Hz", hz)
        hz < 100.0 -> String.format(Locale.US, "%.1f Hz", hz)
        else -> String.format(Locale.US, "%.0f Hz", hz)
    }
}

@Composable
fun ModulationSidePanel() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        EnvPanel()
        LfoPanel()
        RandomPanel()
    }
}

@Composable
private fun EnvPanel() {
    val s = LocalSynth.current
    var tab by remember { mutableIntStateOf(0) }
    val n = tab + 1
    fun k(stage: String) = "env_${n}_$stage"
    val attack = s.f(k("attack"), 0.05f)
    val hold = s.f(k("hold"), 0f)
    val decay = s.f(k("decay"), 0.42f)
    val sustain = s.f(k("sustain"), 1f)
    val release = s.f(k("release"), 0.06f)
    val curve = s.f(k("decay_power"), 0.5f)   // 0.5 → power 0

    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().background(VC.bodyHeading).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0 until 6) {
                        Chip("ENV ${i + 1}", tab == i, VC.modTeal) { tab = i }
                    }
                }
                LinkButton("env_$n")
            }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EnvelopeShapeView(
                    attack, hold, decay, sustain, release, curve * 12f - 6f, VC.modTeal,
                    Modifier.fillMaxWidth().height(78.dp),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    VitalKnob(
                        "ATK", attack, { s.setF(k("attack"), it, it * ENV_TIME_MAX) },
                        size = 34.dp, color = VC.modTeal, modDestination = k("attack"),
                        valueText = envTimeText(attack, ENV_TIME_MAX), showsValue = true,
                    )
                    VitalKnob(
                        "HLD", hold, { s.setF(k("hold"), it, it * ENV_HOLD_MAX) },
                        size = 34.dp, color = VC.modTeal, modDestination = k("hold"),
                        valueText = envTimeText(hold, ENV_HOLD_MAX), showsValue = true,
                    )
                    VitalKnob(
                        "DEC", decay, { s.setF(k("decay"), it, it * ENV_TIME_MAX) },
                        size = 34.dp, color = VC.modTeal, modDestination = k("decay"),
                        valueText = envTimeText(decay, ENV_TIME_MAX), showsValue = true,
                    )
                    VitalKnob(
                        "SUS", sustain, { s.setF(k("sustain"), it) },
                        size = 34.dp, color = VC.modTeal, modDestination = k("sustain"), showsValue = true,
                    )
                    VitalKnob(
                        "REL", release, { s.setF(k("release"), it, it * ENV_TIME_MAX) },
                        size = 34.dp, color = VC.modTeal, modDestination = k("release"),
                        valueText = envTimeText(release, ENV_TIME_MAX), showsValue = true,
                    )
                    VitalKnob(
                        "CURVE", curve, { s.setF(k("decay_power"), it, it * 12f - 6f) },
                        size = 34.dp, color = VC.gold, minValue = -6f, maxValue = 6f, showsValue = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun LfoPanel() {
    val s = LocalSynth.current
    var tab by remember { mutableIntStateOf(0) }
    val n = tab + 1
    fun k(suffix: String) = "lfo_${n}_$suffix"
    val shape = s.i(k("shape_ui"), 1)
    val smooth = s.b(k("smooth"))
    val rate = s.f(k("frequency"), 0.45f)
    val sync = s.i(k("sync"), 1)
    val tempo = s.i(k("tempo"), 7)
    val syncType = s.i(k("sync_type"), 0)
    val target = s.i(k("target"), 0)
    val isHz = sync == 0

    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().background(VC.bodyHeading).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0 until 8) {
                        Chip("LFO ${i + 1}", tab == i, VC.modTeal) { tab = i }
                    }
                }
                LinkButton("lfo_$n")
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LfoShapePreview(shape, smooth, VC.modTeal, Modifier.fillMaxWidth().height(64.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("TRI" to 1, "SIN" to 3, "SQ" to 2, "SAW" to 4).forEach { (name, code) ->
                        Chip(name, false, VC.modTeal, size = 7f, padH = 4.dp, padV = 3.dp) {
                            s.setUi(k("shape_ui"), code.toFloat())
                            s.engine.setLfoShape(tab, code)
                        }
                    }
                    Chip("SMOOTH", smooth, VC.modTeal, size = 7f, padH = 4.dp, padV = 3.dp, selectedText = Color.Black) {
                        s.setB(k("smooth"), !smooth)
                    }
                }

                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    val rateText = when {
                        isHz -> lfoHzText(rate)
                        sync == 4 -> "KEY"
                        else -> (tempoNames.getOrNull(tempo) ?: "") + (if (sync == 2) " D" else if (sync == 3) " T" else "")
                    }
                    VitalKnob(
                        "RATE", rate, { s.setF(k("frequency"), it, it * 16f - 7f) },
                        size = 32.dp, color = VC.modTeal, modDestination = k("frequency"),
                        valueText = rateText, showsValue = true,
                    )
                    VitalKnob("PHASE", s.f(k("phase"), 0f), { s.setF(k("phase"), it) }, size = 32.dp, color = VC.modTeal, modDestination = k("phase"))
                    VitalKnob("AMT", s.f(k("amount"), if (n == 1) 0.3f else 0f), { s.setF(k("amount"), it) }, size = 32.dp, color = VC.modTeal)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf(0 to "TRIG", 2 to "ENV", 1 to "FREE").forEach { (type, name) ->
                            Chip(name, syncType == type, VC.modTeal, size = 7f, padH = 4.dp, padV = 3.dp, selectedText = Color.Black) {
                                s.setI(k("sync_type"), type)
                            }
                        }
                    }
                }

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("SEC", "TEMPO", "DOT", "TRIP", "KEY").forEachIndexed { idx, name ->
                        Chip(name, sync == idx, VC.modTeal, size = 7f, padH = 4.dp, padV = 3.dp, selectedText = Color.Black) {
                            s.setI(k("sync"), idx)
                        }
                    }
                }

                if (sync in 1..3) {
                    Row(
                        Modifier.clip(RoundedCornerShape(3.dp)).background(VC.widgetBg),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KnobLabel("TEMPO")
                        Box(Modifier.size(20.dp, 22.dp).tap { s.setI(k("tempo"), max(0, tempo - 1)) }, contentAlignment = Alignment.Center) {
                            Chevron(0, VC.labelText)
                        }
                        Txt(tempoNames.getOrNull(tempo) ?: "", 9f, VC.modTeal, mono = true, align = TextAlign.Center, modifier = Modifier.width(34.dp))
                        Box(Modifier.size(20.dp, 22.dp).tap { s.setI(k("tempo"), min(tempoNames.size - 1, tempo + 1)) }, contentAlignment = Alignment.Center) {
                            Chevron(1, VC.labelText)
                        }
                    }
                }

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    lfoTargetNames.forEachIndexed { idx, name ->
                        Chip(name, target == idx, VC.modTeal, size = 7f, padH = 4.dp, padV = 3.dp, selectedText = Color.Black) {
                            s.setUi(k("target"), idx.toFloat())
                            s.engine.setLfoTarget(tab, idx)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RandomPanel() {
    val s = LocalSynth.current
    var tab by remember { mutableIntStateOf(0) }
    val n = tab + 1
    fun k(suffix: String) = "random_${n}_$suffix"
    val style = s.i(k("style"), 0)

    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().background(VC.bodyHeading).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0 until 4) {
                        Chip("RND ${i + 1}", tab == i, VC.gold) { tab = i }
                    }
                }
                LinkButton("random_$n")
            }
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt("STYLE", 7f, VC.labelText, FontWeight.Normal)
                    Row(
                        Modifier.clip(RoundedCornerShape(3.dp)).background(VC.widgetBg),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(18.dp, 22.dp).tap { s.setI(k("style"), max(0, style - 1)) }, contentAlignment = Alignment.Center) {
                            Chevron(0, VC.labelText)
                        }
                        Txt(
                            randomStyleNames[min(style, randomStyleNames.size - 1)], 9f, VC.gold,
                            align = TextAlign.Center, modifier = Modifier.width(56.dp),
                        )
                        Box(Modifier.size(18.dp, 22.dp).tap { s.setI(k("style"), min(randomStyleNames.size - 1, style + 1)) }, contentAlignment = Alignment.Center) {
                            Chevron(1, VC.labelText)
                        }
                    }
                }
                VitalKnob(
                    "RATE", s.f(k("frequency"), 0.25f), { s.setF(k("frequency"), it) },
                    size = 32.dp, color = VC.gold, modDestination = k("frequency"),
                )
            }
        }
    }
}

// ───────────────────────── Teclado fino ─────────────────────────

private val WHITE_PCS = setOf(0, 2, 4, 5, 7, 9, 11)
private val BLACK_PCS = setOf(1, 3, 6, 8, 10)

private fun hitNote(x: Float, y: Float, w: Float, h: Float, whites: List<Int>, blacks: List<Int>): Int? {
    if (w <= 0f || x < 0f || y < 0f || x > w || y > h || whites.isEmpty()) return null
    val ww = w / whites.size
    val bw = ww * 0.58f
    val bh = h * 0.58f
    if (y <= bh) {
        for (note in blacks) {
            val bx = whites.count { it < note } * ww - bw * 0.5f
            if (x >= bx && x <= bx + bw) return note
        }
    }
    return whites[min((x / ww).toInt(), whites.size - 1)]
}

@Composable
fun VitalKeyboard(
    modifier: Modifier = Modifier,
    onNoteOn: (Int, Float) -> Unit,
    onNoteOff: (Int) -> Unit,
    onAllNotesOff: () -> Unit,
) {
    var octaveShift by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(setOf<Int>()) }
    val lowest = 48 + octaveShift * 12
    val highest = 72 + octaveShift * 12
    val whites = remember(lowest) { (lowest..highest).filter { it % 12 in WHITE_PCS } }
    val blacks = remember(lowest) { (lowest..highest).filter { it % 12 in BLACK_PCS } }

    Row(modifier.background(VC.headerBg)) {
        // Tira de octava
        Column(
            Modifier.width(40.dp).fillMaxHeight().background(VC.headerBg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Box(
                Modifier.size(28.dp, 18.dp).clip(RoundedCornerShape(2.dp)).background(VC.bodyHeading)
                    .tap { if (octaveShift < 2) { onAllNotesOff(); active = emptySet(); octaveShift += 1 } },
                contentAlignment = Alignment.Center,
            ) { Chevron(2, if (octaveShift < 2) VC.accent else VC.labelText, boxSize = 9.dp) }
            Txt("C${lowest / 12 - 1}", 8f, VC.bodyText, mono = true)
            Box(
                Modifier.size(28.dp, 18.dp).clip(RoundedCornerShape(2.dp)).background(VC.bodyHeading)
                    .tap { if (octaveShift > -2) { onAllNotesOff(); active = emptySet(); octaveShift -= 1 } },
                contentAlignment = Alignment.Center,
            ) { Chevron(3, if (octaveShift > -2) VC.accent else VC.labelText, boxSize = 9.dp) }
        }

        Canvas(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(VC.widgetBg)
                .pointerInput(lowest) {
                    val held = HashMap<Long, Int>()
                    fun release(note: Int) {
                        if (held.values.none { it == note }) {
                            active = active - note
                            onNoteOff(note)
                        }
                    }
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (ch in event.changes) {
                                val id = ch.id.value
                                val prev = held[id]
                                if (ch.pressed) {
                                    val note = hitNote(
                                        ch.position.x, ch.position.y,
                                        this.size.width.toFloat(), this.size.height.toFloat(),
                                        whites, blacks,
                                    )
                                    if (note != prev) {
                                        if (prev != null) { held.remove(id); release(prev) }
                                        if (note != null) {
                                            held[id] = note
                                            if (note !in active) {
                                                active = active + note
                                                onNoteOn(note, if (note % 12 in BLACK_PCS) 0.82f else 0.78f)
                                            }
                                        }
                                    }
                                    ch.consume()
                                } else if (prev != null) {
                                    held.remove(id)
                                    release(prev)
                                    ch.consume()
                                }
                            }
                        }
                    }
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val ww = w / max(whites.size, 1)
            val bw = ww * 0.58f
            val bh = h * 0.58f
            val corner = CornerRadius(4.dp.toPx())

            whites.forEachIndexed { idx, note ->
                val pressed = note in active
                val x = idx * ww
                drawRoundRect(
                    Brush.verticalGradient(
                        if (pressed) listOf(Color(0xFFB8B8B8), Color(0xFFD1D1D1), Color(0xFFC7C7C7))
                        else listOf(Color(0xFFF7F7F7), Color(0xFFE8E8E8), Color(0xFFD6D6D6)),
                        startY = 0f, endY = h,
                    ),
                    Offset(x, 0f), androidx.compose.ui.geometry.Size(ww - 1.dp.toPx(), h), corner,
                )
                if (pressed) {
                    val ph = h * 0.22f
                    drawRoundRect(
                        VC.accent.copy(alpha = 0.45f),
                        Offset(x, h - ph), androidx.compose.ui.geometry.Size(ww - 1.dp.toPx(), ph), CornerRadius(3.dp.toPx()),
                    )
                }
                drawRect(
                    Color.Black.copy(alpha = 0.18f),
                    Offset(x, h - 5.dp.toPx()), androidx.compose.ui.geometry.Size(ww - 1.dp.toPx(), 5.dp.toPx()),
                )
            }
            blacks.forEach { note ->
                val pressed = note in active
                val bx = whites.count { it < note } * ww - bw * 0.5f
                drawRoundRect(
                    Brush.verticalGradient(
                        if (pressed) listOf(Color(0xFF595959), Color(0xFF1F1F1F))
                        else listOf(Color(0xFF474747), Color(0xFF0F0F0F)),
                        startY = 0f, endY = bh,
                    ),
                    Offset(bx, 0f), androidx.compose.ui.geometry.Size(bw, bh), CornerRadius(3.dp.toPx()),
                )
                if (pressed) {
                    val ph = bh * 0.25f
                    drawRoundRect(
                        VC.accent.copy(alpha = 0.55f),
                        Offset(bx, bh - ph), androidx.compose.ui.geometry.Size(bw, ph), CornerRadius(2.dp.toPx()),
                    )
                }
            }
        }
    }
}
