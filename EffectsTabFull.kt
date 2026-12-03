package com.vitalsynth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/* ═════════════════════════════════════════════════════════════════════
 *  EffectsTabFull.kt — port 1:1 de la pestaña EFFECTS de iOS
 *    · VitalAU/AUEffectsInterfaceView.swift
 *    · Vital Synth/EffectsInterfaceView.swift   (compresor multibanda)
 *    · AUEffectsExtraPanel (VitalAUComponents.swift): DELAY TEMPO, FLANGER / PHASER,
 *      COMPRESSOR MODE y DISTORTION FILTER
 *  + tarjeta independiente "OTT" (compresor multibanda de Vital en modo OTT).
 *
 *  Uso (MainActivity, pestaña EFFECTS, dentro de CompositionLocalProvider(LocalSynth …)):
 *      1 -> EffectsTabFull()
 *
 *  Contrato de valores (el mismo que VoiceCards.kt):
 *    · SynthState guarda el valor de UI (normalizado 0..1) bajo el nombre del parámetro de Vital
 *      y al motor se envía el valor convertido (igual que VitalAUViewModel en iOS).
 *    · Los parámetros por banda del compresor (umbral dB, ratio, ganancia dB) se guardan y envían RAW.
 * ═════════════════════════════════════════════════════════════════════ */

// ───────────────────────── IDs de efectos (orden de constants::Effect de Vital) ─────────────────────────

enum class VitalEffectID(val title: String, val shortTitle: String, val color: Color, val onParam: String) {
    CHORUS("CHORUS", "CHO", Color(0xFFAA88FF), "chorus_on"),
    COMPRESSOR("COMPRESSOR", "CMP", Color(0xFF1DC8BE), "compressor_on"),
    DELAY("DELAY", "DLY", Color(0xFFFF78B4), "delay_on"),
    DISTORTION("DISTORTION", "DST", Color(0xFFFF5050), "distortion_on"),
    EQ("EQ", "EQ", Color(0xFFF0E6C8), "eq_on"),
    FILTER_FX("FILTER", "FLT", Color(0xFFFFA03C), "filter_fx_on"),
    FLANGER("FLANGER", "FLA", Color(0xFFFFDC50), "flanger_on"),
    PHASER("PHASER", "PHA", Color(0xFF50DCFF), "phaser_on"),
    REVERB("REVERB", "RVB", Color(0xFF8C78FF), "reverb_on"),
}

private val FX_ALL_MASK = (1 shl VitalEffectID.values().size) - 1

private val fxTempoNames = listOf(
    "FRZ", "32/1", "16/1", "8/1", "4/1", "2/1", "1/1", "1/2", "1/4", "1/8", "1/16", "1/32", "1/64",
)
private val fxDistortionFilterOrderNames = listOf("OFF", "PRE", "POST")
private val fxCompressorModeNames = listOf("MULTIBAND", "LOW", "HIGH", "SINGLE")

// ───────────────────────── Especificación de parámetros (UI 0..1 ↔ valor del motor) ─────────────────────────

private class FxSpec(val name: String, val lo: Float, val hi: Float, val def: Float)

private val FX_SPECS: Map<String, FxSpec> = listOf(
    FxSpec("chorus_dry_wet", 0f, 1f, 0f),
    FxSpec("chorus_feedback", -0.95f, 0.95f, 0.5f),
    FxSpec("chorus_mod_depth", 0f, 1f, 0.5f),
    FxSpec("chorus_frequency", -6f, 3f, 0.333f),
    FxSpec("compressor_mix", 0f, 1f, 1f),
    FxSpec("compressor_attack", 0f, 1f, 0.5f),
    FxSpec("compressor_release", 0f, 1f, 0.5f),
    FxSpec("delay_dry_wet", 0f, 1f, 0f),
    FxSpec("delay_feedback", -1f, 1f, 0.5f),
    FxSpec("delay_frequency", -2f, 9f, 0.3636f),
    FxSpec("distortion_mix", 0f, 1f, 0f),
    FxSpec("distortion_drive", -30f, 30f, 0.5f),
    FxSpec("eq_low_gain", -15f, 15f, 0.5f),
    FxSpec("eq_band_gain", -15f, 15f, 0.5f),
    FxSpec("eq_high_gain", -15f, 15f, 0.5f),
    FxSpec("filter_fx_cutoff", 8f, 136f, 0.40625f),
    FxSpec("filter_fx_resonance", 0f, 1f, 0.5f),
    FxSpec("flanger_dry_wet", 0f, 1f, 0f),
    FxSpec("flanger_feedback", -1f, 1f, 0.5f),
    FxSpec("flanger_mod_depth", 0f, 1f, 0.5f),
    FxSpec("flanger_center", 8f, 136f, 0.4375f),
    FxSpec("flanger_frequency", -5f, 2f, 1f),
    FxSpec("phaser_dry_wet", 0f, 1f, 0f),
    FxSpec("phaser_feedback", 0f, 1f, 0.5f),
    FxSpec("phaser_center", 8f, 136f, 0.5625f),
    FxSpec("phaser_mod_depth", 0f, 48f, 0.5f),
    FxSpec("phaser_frequency", -5f, 2f, 2f / 7f),
    FxSpec("reverb_dry_wet", 0f, 1f, 0f),
    FxSpec("reverb_size", 0f, 1f, 0.5f),
    FxSpec("reverb_decay_time", -6f, 6f, 0.5f),
    FxSpec("reverb_chorus_amount", 0f, 1f, 0.2236f),
    FxSpec("distortion_filter_cutoff", 8f, 136f, 0.5625f),
    FxSpec("distortion_filter_resonance", 0f, 1f, 0.5f),
    FxSpec("distortion_filter_blend", 0f, 2f, 0f),
).associateBy { it.name }

/** Parámetros enteros / interruptores que se copian tal cual desde el motor. */
private val FX_INT_PARAMS = listOf(
    "chorus_on", "compressor_on", "delay_on", "distortion_on", "eq_on", "filter_fx_on",
    "flanger_on", "phaser_on", "reverb_on",
    "compressor_enabled_bands", "distortion_type", "distortion_filter_order",
    "delay_tempo", "delay_aux_tempo",
)

private val COMP_BANDS = listOf("low", "band", "high")

private val COMP_DEFAULTS: Map<String, Float> = mapOf(
    "compressor_low_upper_threshold" to -28f, "compressor_band_upper_threshold" to -25f, "compressor_high_upper_threshold" to -30f,
    "compressor_low_lower_threshold" to -35f, "compressor_band_lower_threshold" to -36f, "compressor_high_lower_threshold" to -35f,
    "compressor_low_upper_ratio" to 0.9f, "compressor_band_upper_ratio" to 0.857f, "compressor_high_upper_ratio" to 1.0f,
    "compressor_low_lower_ratio" to 0.8f, "compressor_band_lower_ratio" to 0.8f, "compressor_high_lower_ratio" to 0.8f,
    "compressor_low_gain" to 16.3f, "compressor_band_gain" to 11.7f, "compressor_high_gain" to 16.3f,
)

// ───────────────────────── Orden de la cadena (encode/decode de Vital) ─────────────────────────

private fun encodeFxOrder(order: List<Int>): Float {
    var code = 0L
    for (i in 1 until order.size) {
        var index = 0
        for (j in 0 until i) if (order[i] < order[j]) index++
        code *= (i + 1).toLong()
        code += index.toLong()
    }
    return code.toFloat()
}

private fun decodeFxOrder(floatCode: Float, size: Int = 9): List<Int> {
    var code = floatCode.toInt().coerceAtLeast(0)
    val order = MutableList(size) { it }
    for (i in 0 until size) {
        val remaining = size - i
        val index = remaining - 1
        val inversions = code % remaining
        code /= remaining
        val placement = order[index - inversions]
        var j = index - inversions
        while (j < index) {
            order[j] = order[j + 1]
            j++
        }
        order[index] = placement
    }
    return if (order.toSet() == (0 until size).toSet()) order else List(size) { it }
}

// ───────────────────────── Acceso al estado / motor ─────────────────────────

private fun SynthState.fxOrder(): List<Int> = decodeFxOrder(f("effect_chain_order", 0f))

private fun SynthState.fxEnabled(fx: VitalEffectID): Boolean = b(fx.onParam)

private fun SynthState.setFxEnabled(fx: VitalEffectID, on: Boolean) {
    setB(fx.onParam, on)
    if (fx == VitalEffectID.EQ) setB("equalizer_on", on)
}

private fun SynthState.moveFx(idx: Int, delta: Int) {
    val order = fxOrder()
    val j = idx + delta
    if (idx !in order.indices || j !in order.indices) return
    val m = order.toMutableList()
    val t = m[idx]
    m[idx] = m[j]
    m[j] = t
    setF("effect_chain_order", encodeFxOrder(m))
}

/** Lee los valores del motor (como loadEffectChainOrder / refresh de iOS). Si el motor no está listo no toca nada. */
private fun SynthState.seedFxFromEngine() {
    val e = engine
    val probe = abs(e.getParam("reverb_size")) + abs(e.getParam("compressor_attack")) +
        abs(e.getParam("delay_feedback")) + abs(e.getParam("chorus_feedback"))
    if (probe == 0f) return
    for (spec in FX_SPECS.values) {
        val raw = e.getParam(spec.name)
        setUi(spec.name, ((raw - spec.lo) / (spec.hi - spec.lo)).coerceIn(0f, 1f))
    }
    for (name in FX_INT_PARAMS) setUi(name, e.getParam(name))
    setUi("equalizer_on", e.getParam("eq_on"))
    for (band in COMP_BANDS) {
        for (suffix in listOf("upper_threshold", "upper_ratio", "lower_threshold", "lower_ratio", "gain")) {
            val key = "compressor_${band}_$suffix"
            setUi(key, e.getParam(key))
        }
    }
    val code = e.getParam("effect_chain_order")
    setUi("effect_chain_order", code)
}

// ───────────────────────── OTT (compresor multibanda de Vital) ─────────────────────────

/** Ganancias de banda del modo OTT (dB), igual que setCompressorMode(multibandOTT:) de iOS. */
private val OTT_BASE_GAIN = mapOf("low" to 9f, "band" to 6f, "high" to 9f)

private fun SynthState.ottActive(): Boolean =
    b("ott_on") && b("compressor_on") && i("compressor_enabled_bands") == 0

/**
 * Configura el compresor multibanda de Vital como OTT:
 *   compressor_on = 1, compressor_enabled_bands = 0 (multibanda: low + band + high)
 *   TIME     → compressor_attack / compressor_release
 *   UPWARD   → compressor_{low,band,high}_lower_ratio   (compresión hacia arriba, sube lo débil)
 *   DOWNWARD → compressor_{low,band,high}_upper_ratio   (compresión hacia abajo, baja lo fuerte)
 *   IN GAIN  → desplaza los umbrales superior/inferior de las 3 bandas (±12 dB)
 *   OUT GAIN → compressor_{low,band,high}_gain  (base OTT 9 / 6 / 9 dB  ± 12 dB)
 *   DEPTH    → compressor_mix  (se escribe directo desde la perilla)
 */
private fun SynthState.applyOtt() {
    val time = f("ott_time", 0.5f)
    val up = f("ott_upward", 0.8f).coerceIn(0f, 1f)
    val down = f("ott_downward", 0.9f).coerceIn(0f, 1f)
    val inDb = (f("ott_in", 0.5f) - 0.5f) * 24f
    val outDb = (f("ott_out", 0.5f) - 0.5f) * 24f

    setB("compressor_on", true)
    setI("compressor_enabled_bands", 0)
    setF("compressor_attack", time)
    setF("compressor_release", time)
    for (band in COMP_BANDS) {
        val upperTh = (COMP_DEFAULTS.getValue("compressor_${band}_upper_threshold") - inDb).coerceIn(-80f, 0f)
        val lowerTh = (COMP_DEFAULTS.getValue("compressor_${band}_lower_threshold") - inDb).coerceIn(-80f, 0f)
        setF("compressor_${band}_upper_threshold", upperTh)
        setF("compressor_${band}_lower_threshold", lowerTh)
        setF("compressor_${band}_upper_ratio", down)
        setF("compressor_${band}_lower_ratio", up)
        setF("compressor_${band}_gain", ((OTT_BASE_GAIN[band] ?: 0f) + outDb).coerceIn(-30f, 30f))
    }
}

private fun SynthState.toggleOtt() {
    if (ottActive()) {
        setUi("ott_on", 0f)
        setB("compressor_on", false)
    } else {
        setUi("ott_on", 1f)
        applyOtt()
    }
}

private fun SynthState.setCompressorModeOtt(multiband: Boolean) {
    if (multiband) {
        setI("compressor_enabled_bands", 0)
        setF("compressor_low_gain", 9f)
        setF("compressor_band_gain", 6f)
        setF("compressor_high_gain", 9f)
        setB("compressor_on", true)
    } else {
        setI("compressor_enabled_bands", 3)
    }
}

// ───────────────────────── Pieza principal ─────────────────────────

@Composable
fun EffectsTabFull() {
    val synth = LocalSynth.current
    var sel by rememberSaveable { mutableStateOf(-1) } // bitmask de paneles abiertos; -1 = sin inicializar

    LaunchedEffect(Unit) {
        synth.seedFxFromEngine()
        if (sel == -1) {
            var mask = 0
            for (fx in VitalEffectID.values()) if (synth.fxEnabled(fx)) mask = mask or (1 shl fx.ordinal)
            if (mask == 0) mask = 1 shl synth.fxOrder().first()
            sel = mask
        }
    }
    val mask = if (sel == -1) 0 else sel

    fun enabledMask(): Int {
        var m = 0
        for (fx in VitalEffectID.values()) if (synth.fxEnabled(fx)) m = m or (1 shl fx.ordinal)
        return m
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FxOrderRail(
                modifier = Modifier
                    .width(136.dp)
                    .fillMaxHeight(),
                mask = mask,
                onMask = { sel = it },
                enabledMask = ::enabledMask,
            )
            FxDetailViewport(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                mask = mask,
                onMask = { sel = it },
                enabledMask = ::enabledMask,
            )
        }
        FxExtraPanel()
    }
}

// ───────────────────────── Columna izquierda: ORDER ─────────────────────────

@Composable
private fun FxOrderRail(modifier: Modifier, mask: Int, onMask: (Int) -> Unit, enabledMask: () -> Int) {
    val synth = LocalSynth.current
    val order = synth.fxOrder()

    Panel(modifier) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(VC.bodyHeading)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Txt("ORDER", size = 9f, color = VC.labelText) }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                order.forEachIndexed { idx, fxIndex ->
                    val fx = VitalEffectID.values()[fxIndex]
                    FxRailRow(fx, idx, order.size, mask, onMask)
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .background(VC.bodyHeading)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Chip("ALL", selected = mask == FX_ALL_MASK, selectedBg = VC.accent, padH = 6.dp, padV = 4.dp) {
                    onMask(FX_ALL_MASK)
                }
                Chip("ON", selected = false, selectedBg = VC.accent, padH = 6.dp, padV = 4.dp) {
                    onMask(enabledMask())
                }
                Chip("NONE", selected = mask == 0, selectedBg = VC.accent, padH = 6.dp, padV = 4.dp) {
                    onMask(0)
                }
            }
        }
    }
}

@Composable
private fun FxRailRow(fx: VitalEffectID, idx: Int, count: Int, mask: Int, onMask: (Int) -> Unit) {
    val synth = LocalSynth.current
    val on = synth.fxEnabled(fx)
    val bit = 1 shl fx.ordinal
    val isSel = (mask and bit) != 0
    val shape = RoundedCornerShape(4.dp)

    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isSel) fx.color.copy(alpha = 0.18f) else VC.widgetBg)
            .border(if (isSel) 1.2.dp else 1.dp, if (isSel) fx.color.copy(alpha = 0.7f) else VC.panelEdge, shape)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Flechas ▲/▼ para reordenar en vivo
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(20.dp, 15.dp)
                    .tap { synth.moveFx(idx, -1) },
                contentAlignment = Alignment.Center,
            ) { Chevron(2, if (idx > 0) VC.bodyText else VC.powerOff) }
            Box(
                Modifier
                    .size(20.dp, 15.dp)
                    .tap { synth.moveFx(idx, +1) },
                contentAlignment = Alignment.Center,
            ) { Chevron(3, if (idx < count - 1) VC.bodyText else VC.powerOff) }
        }

        // LED de encendido
        Box(
            Modifier
                .size(20.dp)
                .tap {
                    synth.setFxEnabled(fx, !on)
                    if (!on) onMask(mask or bit)
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (on) fx.color else VC.powerOff)
            )
        }

        Txt(
            text = fx.title,
            size = 9f,
            color = if (isSel) VC.bodyText else VC.labelText,
            modifier = Modifier
                .weight(1f)
                .tap { onMask(if (isSel) mask and bit.inv() else mask or bit) },
        )
    }
}

// ───────────────────────── Viewport derecho (OTT + paneles abiertos) ─────────────────────────

@Composable
private fun FxDetailViewport(modifier: Modifier, mask: Int, onMask: (Int) -> Unit, enabledMask: () -> Int) {
    val synth = LocalSynth.current
    val order = synth.fxOrder()
    val open = order.map { VitalEffectID.values()[it] }.filter { (mask and (1 shl it.ordinal)) != 0 }
    val count = open.size

    Panel(modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(VC.bodyHeading)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt("EFFECTS", size = 9f, color = VC.labelText)
                Spacer(Modifier.weight(1f))
                Txt(
                    text = if (count == 0) "tap to open · multi-select" else "$count open",
                    size = 9f,
                    color = VC.labelText,
                    weight = FontWeight.Normal,
                )
            }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Tarjeta OTT independiente (no hace falta abrir COMPRESSOR)
                OttCard()

                if (count == 0) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(VC.widgetBg)
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Txt(
                            "Select one or more effects in the order list",
                            size = 12f, color = VC.labelText, weight = FontWeight.Medium, align = TextAlign.Center,
                        )
                        Txt(
                            "Show Enabled", size = 11f, color = VC.accent,
                            modifier = Modifier.tap { onMask(enabledMask()) },
                        )
                    }
                } else {
                    open.forEach { fx -> FxDetailSection(fx, onClose = { onMask(mask and (1 shl fx.ordinal).inv()) }) }
                }
            }
        }
    }
}

@Composable
private fun FxDetailSection(fx: VitalEffectID, onClose: () -> Unit) {
    val synth = LocalSynth.current
    val on = synth.fxEnabled(fx)
    val shape = RoundedCornerShape(5.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (on) 1f else 0.72f)
            .clip(shape)
            .background(VC.widgetBg)
            .border(1.dp, fx.color.copy(alpha = if (on) 0.45f else 0.15f), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(22.dp)
                    .tap { synth.setFxEnabled(fx, !on) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(if (on) fx.color else VC.powerOff)
                )
            }
            Txt(fx.title, size = 12f, color = VC.bodyText, weight = FontWeight.Black, letterSpacing = 1f)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(22.dp).tap(onClose), contentAlignment = Alignment.Center) {
                Txt("✕", size = 10f, color = VC.labelText)
            }
        }
        FxKnobs(fx)
    }
}

// ───────────────────────── Perillas de cada efecto ─────────────────────────

/** Perilla de un parámetro de FX con su especificación (rango, valor por defecto) y auto-encendido opcional. */
@Composable
private fun FxKnob(
    label: String,
    param: String,
    color: Color,
    size: Dp = 40.dp,
    modDest: String? = null,
    autoOn: String? = null,
    syncOff: String? = null,
) {
    val synth = LocalSynth.current
    val spec = FX_SPECS.getValue(param)
    VitalKnob(
        label = label,
        value = synth.f(param, spec.def),
        onValueChange = { v ->
            val ui = v.coerceIn(0f, 1f)
            if (syncOff != null) synth.setB(syncOff, false)
            synth.setF(param, ui, spec.lo + ui * (spec.hi - spec.lo))
            if (autoOn != null && ui > 0.01f && !synth.b(autoOn)) synth.setB(autoOn, true)
        },
        size = size,
        color = color,
        modDestination = modDest,
    )
}

@Composable
private fun KnobRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) { content() }
}

@Composable
private fun FxKnobs(fx: VitalEffectID) {
    val c = fx.color
    when (fx) {
        VitalEffectID.CHORUS -> KnobRow {
            FxKnob("MIX", "chorus_dry_wet", c, autoOn = "chorus_on")
            FxKnob("FDBK", "chorus_feedback", c)
            FxKnob("DEPTH", "chorus_mod_depth", c)
            FxKnob("FREQ", "chorus_frequency", c)
        }
        VitalEffectID.COMPRESSOR -> CompressorControls(fx)
        VitalEffectID.DELAY -> KnobRow {
            FxKnob("MIX", "delay_dry_wet", c, autoOn = "delay_on")
            FxKnob("FDBK", "delay_feedback", c)
            FxKnob("FREQ", "delay_frequency", c)
        }
        VitalEffectID.DISTORTION -> {
            val synth = LocalSynth.current
            val type = synth.i("distortion_type")
            KnobRow {
                FxKnob("MIX", "distortion_mix", c, autoOn = "distortion_on")
                FxKnob("DRIVE", "distortion_drive", c)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt("TYPE", size = 8f, color = VC.labelText)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (t in 0 until 5) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (type == t) c else VC.bodyHeading)
                                    .tap { synth.setI("distortion_type", t) },
                                contentAlignment = Alignment.Center,
                            ) { Txt("${t + 1}", size = 9f, color = if (type == t) Color.Black else VC.labelText) }
                        }
                    }
                }
            }
        }
        VitalEffectID.EQ -> KnobRow {
            FxKnob("LOW", "eq_low_gain", c)
            FxKnob("MID", "eq_band_gain", c)
            FxKnob("HIGH", "eq_high_gain", c)
        }
        VitalEffectID.FILTER_FX -> KnobRow {
            FxKnob("CUTOFF", "filter_fx_cutoff", c)
            FxKnob("RES", "filter_fx_resonance", c)
        }
        VitalEffectID.FLANGER -> KnobRow {
            FxKnob("MIX", "flanger_dry_wet", c, autoOn = "flanger_on")
            FxKnob("FDBK", "flanger_feedback", c)
            FxKnob("DEPTH", "flanger_mod_depth", c)
            FxKnob("CTR", "flanger_center", c)
        }
        VitalEffectID.PHASER -> KnobRow {
            FxKnob("MIX", "phaser_dry_wet", c, autoOn = "phaser_on")
            FxKnob("FDBK", "phaser_feedback", c)
            FxKnob("CTR", "phaser_center", c)
            FxKnob("DEPTH", "phaser_mod_depth", c)
        }
        VitalEffectID.REVERB -> KnobRow {
            FxKnob("MIX", "reverb_dry_wet", c, autoOn = "reverb_on")
            FxKnob("SIZE", "reverb_size", c)
            FxKnob("DECAY", "reverb_decay_time", c)
            FxKnob("CHORUS", "reverb_chorus_amount", c)
        }
    }
}

// ───────────────────────── Compresor multibanda (EffectsInterfaceView.swift) ─────────────────────────

/** Perilla por banda: valor RAW del motor (umbral dB, ratio, ganancia dB) mapeado a 0..1. */
@Composable
private fun CompKnob(label: String, key: String, lo: Float, hi: Float, color: Color) {
    val synth = LocalSynth.current
    val raw = synth.f(key, COMP_DEFAULTS[key] ?: lo)
    VitalKnob(
        label = label,
        value = ((raw - lo) / (hi - lo)).coerceIn(0f, 1f),
        onValueChange = { v -> synth.setF(key, lo + v.coerceIn(0f, 1f) * (hi - lo)) },
        size = 32.dp,
        color = color,
    )
}

private fun compressorBandVisible(bands: Int, band: String): Boolean = when (bands) {
    1 -> band != "high"
    2 -> band != "low"
    3 -> band == "band"
    else -> true
}

@Composable
private fun CompressorBandColumn(band: String, title: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(VC.bodyHeading)
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) { Txt(title, size = 9f, color = VC.bodyText, letterSpacing = 1f) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CompKnob("UP TH", "compressor_${band}_upper_threshold", -80f, 0f, color)
            CompKnob("UP RT", "compressor_${band}_upper_ratio", 0f, 1f, color)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CompKnob("LO TH", "compressor_${band}_lower_threshold", -80f, 0f, color)
            CompKnob("LO RT", "compressor_${band}_lower_ratio", -1f, 1f, color)
        }
        CompKnob("GAIN", "compressor_${band}_gain", -30f, 30f, color)
    }
}

@Composable
private fun CompressorControls(fx: VitalEffectID) {
    val synth = LocalSynth.current
    val bands = synth.i("compressor_enabled_bands").coerceIn(0, 3)
    val c = fx.color

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Modo: Multiband / Low / High / Single
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt("MODE", size = 8f, color = VC.labelText, modifier = Modifier.padding(end = 4.dp))
            fxCompressorModeNames.forEachIndexed { idx, name ->
                Chip(name, selected = bands == idx, selectedBg = c, size = 9f, padH = 8.dp, padV = 6.dp) {
                    synth.setI("compressor_enabled_bands", idx)
                }
            }
        }

        KnobRow {
            FxKnob("MIX", "compressor_mix", c)
            FxKnob("ATK", "compressor_attack", c)
            FxKnob("REL", "compressor_release", c)
            Spacer(Modifier.width(40.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            if (compressorBandVisible(bands, "low")) CompressorBandColumn("low", "LOW", c, Modifier.weight(1f))
            if (compressorBandVisible(bands, "band")) {
                CompressorBandColumn("band", if (bands == 3) "SINGLE" else "BAND", c, Modifier.weight(1f))
            }
            if (compressorBandVisible(bands, "high")) CompressorBandColumn("high", "HIGH", c, Modifier.weight(1f))
        }
    }
}

// ───────────────────────── Tarjeta independiente OTT ─────────────────────────

@Composable
private fun OttCard() {
    val synth = LocalSynth.current
    val color = VitalEffectID.COMPRESSOR.color
    val active = synth.ottActive()
    val shape = RoundedCornerShape(5.dp)

    fun dbText(ui: Float) = String.format(Locale.US, "%+.1f dB", (ui - 0.5f) * 24f)
    fun pctText(ui: Float) = "${(ui * 100f).toInt()}%"

    val time = synth.f("ott_time", 0.5f)
    val upward = synth.f("ott_upward", 0.8f)
    val downward = synth.f("ott_downward", 0.9f)
    val inGain = synth.f("ott_in", 0.5f)
    val outGain = synth.f("ott_out", 0.5f)
    val depth = synth.f("compressor_mix", 1f)

    fun setOttUi(key: String, v: Float) {
        synth.setUi(key, v.coerceIn(0f, 1f))
        if (synth.ottActive()) synth.applyOtt()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (active) 1f else 0.85f)
            .clip(shape)
            .background(VC.widgetBg)
            .border(1.dp, color.copy(alpha = if (active) 0.6f else 0.2f), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(22.dp)
                    .tap { synth.toggleOtt() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(if (active) color else VC.powerOff)
                )
            }
            Txt("OTT", size = 12f, color = VC.bodyText, weight = FontWeight.Black, letterSpacing = 1f)
            Txt("MULTIBAND UPWARD / DOWNWARD", size = 8f, color = VC.labelText, weight = FontWeight.Normal)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Chip("OFF", selected = !active, selectedBg = VC.powerOff, selectedText = VC.bodyText, size = 9f, padH = 8.dp, padV = 5.dp) {
                    if (active) synth.toggleOtt()
                }
                Chip("ON", selected = active, selectedBg = color, size = 9f, padH = 8.dp, padV = 5.dp) {
                    if (!active) synth.toggleOtt()
                }
            }
        }

        KnobRow {
            VitalKnob(
                label = "DEPTH", value = depth,
                onValueChange = { synth.setF("compressor_mix", it.coerceIn(0f, 1f)) },
                size = 40.dp, color = color, valueText = pctText(depth), showsValue = true,
            )
            VitalKnob(
                label = "TIME", value = time, onValueChange = { setOttUi("ott_time", it) },
                size = 40.dp, color = color, valueText = pctText(time), showsValue = true,
            )
            VitalKnob(
                label = "UPWARD", value = upward, onValueChange = { setOttUi("ott_upward", it) },
                size = 40.dp, color = color, valueText = pctText(upward), showsValue = true,
            )
            VitalKnob(
                label = "DOWNWARD", value = downward, onValueChange = { setOttUi("ott_downward", it) },
                size = 40.dp, color = color, valueText = pctText(downward), showsValue = true,
            )
            VitalKnob(
                label = "IN GAIN", value = inGain, onValueChange = { setOttUi("ott_in", it) },
                size = 40.dp, color = color, valueText = dbText(inGain), showsValue = true,
            )
            VitalKnob(
                label = "OUT GAIN", value = outGain, onValueChange = { setOttUi("ott_out", it) },
                size = 40.dp, color = color, valueText = dbText(outGain), showsValue = true,
            )
        }
    }
}

// ───────────────────────── Paneles inferiores (AUEffectsExtraPanel) ─────────────────────────

@Composable
private fun FxBlockHeader(text: String, color: Color) {
    Txt(
        text = text,
        size = 9f,
        color = color,
        letterSpacing = 1f,
        modifier = Modifier
            .fillMaxWidth()
            .background(VC.bodyHeading)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

@Composable
private fun FxTempoStepper(label: String, value: Int, color: Color, onChange: (Int) -> Unit) {
    val maxIdx = max(0, fxTempoNames.size - 1)
    val idx = value.coerceIn(0, maxIdx)
    Row(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(VC.widgetBg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KnobLabel(label)
        Box(Modifier.size(20.dp, 22.dp).tap { onChange(max(0, idx - 1)) }, contentAlignment = Alignment.Center) {
            Chevron(0, VC.labelText)
        }
        Txt(fxTempoNames[idx], size = 9f, color = color, mono = true, align = TextAlign.Center, modifier = Modifier.width(34.dp))
        Box(Modifier.size(20.dp, 22.dp).tap { onChange(min(maxIdx, idx + 1)) }, contentAlignment = Alignment.Center) {
            Chevron(1, VC.labelText)
        }
    }
}

@Composable
private fun FxVDivider() {
    Box(
        Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(Color.White.copy(alpha = 0.08f))
    )
}

@Composable
private fun FxExtraPanel() {
    val synth = LocalSynth.current
    val delayColor = VitalEffectID.DELAY.color
    val flangerColor = VitalEffectID.FLANGER.color
    val phaserColor = VitalEffectID.PHASER.color
    val compColor = VitalEffectID.COMPRESSOR.color
    val distColor = VitalEffectID.DISTORTION.color

    val delayTempo = synth.i("delay_tempo", 9)
    val delayAuxTempo = synth.i("delay_aux_tempo", 9)
    val bands = synth.i("compressor_enabled_bands")
    val filterOrder = synth.i("distortion_filter_order").coerceIn(0, 2)

    Panel(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
        ) {
            // DELAY TEMPO (MAIN / AUX) — Vital limita ambos tempos a 4…12
            Column(Modifier.width(150.dp)) {
                FxBlockHeader("DELAY TEMPO", delayColor)
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FxTempoStepper("MAIN", delayTempo, delayColor) {
                        synth.setB("delay_sync", true)
                        synth.setI("delay_tempo", it.coerceIn(4, 12))
                    }
                    FxTempoStepper("AUX", delayAuxTempo, delayColor) {
                        synth.setB("delay_aux_sync", true)
                        synth.setI("delay_aux_tempo", it.coerceIn(4, 12))
                    }
                }
            }
            FxVDivider()

            // FLANGER / PHASER (FLG FREQ / PHS FREQ)
            Column(Modifier.width(140.dp)) {
                FxBlockHeader("FLANGER / PHASER", flangerColor)
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    FxKnob(
                        "FLG FREQ", "flanger_frequency", flangerColor, size = 34.dp,
                        modDest = "flanger_frequency", syncOff = "flanger_sync",
                    )
                    FxKnob(
                        "PHS FREQ", "phaser_frequency", phaserColor, size = 34.dp,
                        modDest = "phaser_frequency", syncOff = "phaser_sync",
                    )
                }
            }
            FxVDivider()

            // COMPRESSOR MODE (SINGLE / MULTIBAND OTT)
            Column(Modifier.width(130.dp)) {
                FxBlockHeader("COMPRESSOR MODE", compColor)
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Chip(
                        "SINGLE", selected = bands == 3, selectedBg = compColor,
                        modifier = Modifier.fillMaxWidth(), padV = 5.dp,
                    ) { synth.setCompressorModeOtt(false) }
                    Chip(
                        "MULTIBAND (OTT)", selected = bands == 0, selectedBg = compColor,
                        modifier = Modifier.fillMaxWidth(), padV = 5.dp,
                    ) { synth.setCompressorModeOtt(true) }
                }
            }
            FxVDivider()

            // DISTORTION FILTER (OFF / PRE / POST, CUTOFF, RES, BLEND)
            Column(Modifier.width(260.dp)) {
                FxBlockHeader("DISTORTION FILTER", distColor)
                Row(
                    Modifier
                        .padding(8.dp)
                        .alpha(if (filterOrder == 0) 0.55f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        fxDistortionFilterOrderNames.forEachIndexed { idx, name ->
                            Chip(
                                name, selected = filterOrder == idx, selectedBg = distColor,
                                modifier = Modifier.width(38.dp), padH = 0.dp, padV = 3.dp,
                            ) { synth.setI("distortion_filter_order", idx) }
                        }
                    }
                    FxKnob("CUTOFF", "distortion_filter_cutoff", distColor, size = 34.dp, modDest = "distortion_filter_cutoff")
                    FxKnob("RES", "distortion_filter_resonance", distColor, size = 34.dp, modDest = "distortion_filter_resonance")
                    FxKnob("BLEND", "distortion_filter_blend", distColor, size = 34.dp, modDest = "distortion_filter_blend")
                }
            }
        }
    }
}
