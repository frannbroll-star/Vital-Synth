package com.vitalsynth

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

val BgDark = VC.background; val CardBg = VC.body; val Purple = VC.accent; val Cyan = VC.modTeal; val Orange = VC.gold; val Green = VC.modRing

@Composable
fun FilterMonoCardAU(modifier: Modifier, engine: VitalEngineWrapper, dragModSource: String?, onSelectMod: (String?) -> Unit) {
    var f1On by remember { mutableStateOf(false) }; var mono by remember { mutableStateOf(false) }; var legato by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxHeight().background(CardBg, RoundedCornerShape(6.dp)).padding(6.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(14.dp).background(if (f1On) Green else Color.DarkGray, RoundedCornerShape(3.dp)).clickable {
                    f1On = !f1On; engine.setParameter("filter_1_on", if (f1On) 1f else 0f); engine.setParameter("filter_1_osc1_input", 1f); engine.setParameter("filter_1_osc2_input", 1f)
                })
                Spacer(Modifier.width(5.dp)); Text("FILTER 1", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Row {
                ChipToggle("MONO", mono, Orange) { mono = !mono; engine.setParameter("polyphony", if (mono) 1f else 8f) }
                Spacer(Modifier.width(4.dp))
                ChipToggle("LEGATO", legato, Cyan) { legato = !legato; engine.setParameter("legato", if (legato) 1f else 0f) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            VitalKnobAU("CUT", "filter_1_cutoff", 0.75f, Green, engine, dragModSource, onSelectMod) { engine.setParameter("filter_1_cutoff", 8f + it * 128f) }
            VitalKnobAU("RES", "filter_1_resonance", 0.15f, Green, engine, dragModSource, onSelectMod)
            VitalKnobAU("DRIVE", "filter_1_drive", 0f, Green, engine, dragModSource, onSelectMod) { engine.setParameter("filter_1_drive", it * 20f) }
            VitalKnobAU("GLIDE", "portamento_time", 0f, Orange, engine, dragModSource, onSelectMod)
        }
    }
}

@Composable
fun EffectsTabAU(engine: VitalEngineWrapper) {
    val fx = listOf(Triple("CHORUS", "chorus_on", "chorus_dry_wet"), Triple("COMP", "compressor_on", "compressor_mix"), Triple("DELAY", "delay_on", "delay_dry_wet"), Triple("DIST", "distortion_on", "distortion_mix"), Triple("EQ", "eq_on", "eq_low_gain"), Triple("FILTER", "filter_fx_on", "filter_fx_cutoff"), Triple("FLANG", "flanger_on", "flanger_dry_wet"), Triple("PHASE", "phaser_on", "phaser_dry_wet"), Triple("REVERB", "reverb_on", "reverb_dry_wet"))
    Row(modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fx.forEach { (label, onP, mixP) ->
            var on by remember { mutableStateOf(false) }
            Column(modifier = Modifier.width(105.dp).fillMaxHeight().background(CardBg, RoundedCornerShape(6.dp)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                ChipToggle(label, on, Purple) { on = !on; engine.setParameter(onP, if (on) 1f else 0f) }
                VitalKnobAU("MIX", mixP, 0.35f, Purple, engine, null, {})
            }
        }
    }
}

@Composable
fun MatrixTabAU(engine: VitalEngineWrapper) {
    var refresh by remember { mutableIntStateOf(0) }
    val jsonText = remember(refresh) { engine.listModulationsJSON() }
    Column(modifier = Modifier.fillMaxSize().background(CardBg, RoundedCornerShape(6.dp)).padding(8.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("MODULATION MATRIX (Tocá MOD ENV/LFO en VOICE y luego tocá una perilla)", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("REFRESH", color = Purple, fontSize = 11.sp, modifier = Modifier.clickable { refresh++ })
        }
        Spacer(Modifier.height(6.dp)); Text(jsonText, color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

@Composable
fun AdvancedTabAU(engine: VitalEngineWrapper) {
    Row(modifier = Modifier.fillMaxSize().background(CardBg, RoundedCornerShape(6.dp)).padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        VitalKnobAU("POLY", "polyphony", 0.5f, Cyan, engine, null, {}) { engine.setParameter("polyphony", 1f + (it * 15f).roundToInt()) }
        VitalKnobAU("BEND", "pitch_bend_range", 0.1f, Cyan, engine, null, {}) { engine.setParameter("pitch_bend_range", (it * 24f).roundToInt().toFloat()) }
        Box(modifier = Modifier.background(Color(0xFFEF4444), RoundedCornerShape(6.dp)).clickable { engine.allNotesOff() }.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("PANIC (ALL NOTES OFF)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable
fun VitalKnobAU(label: String, paramId: String, defaultVal: Float, accent: Color, engine: VitalEngineWrapper, dragModSource: String?, onSelectMod: (String?) -> Unit, customSetter: ((Float) -> Unit)? = null) {
    var value by remember { mutableFloatStateOf(defaultVal) }; var hasMod by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(44.dp)) {
        Canvas(modifier = Modifier.size(34.dp).clickable {
            if (dragModSource != null) { engine.connectModulation(dragModSource, paramId, 0.5f); hasMod = true; onSelectMod(null) }
        }.pointerInput(paramId) {
            detectDragGestures { change, dragAmount ->
                change.consume(); value = (value - dragAmount.y / 180f).coerceIn(0f, 1f)
                if (customSetter != null) customSetter(value) else engine.setParameter(paramId, value)
            }
        }) {
            drawCircle(Color(0xFF111318), radius = size.minDimension / 2f)
            drawArc(Color.DarkGray, 135f, 270f, false, style = Stroke(width = 4f, cap = StrokeCap.Round))
            drawArc(accent, 135f, 270f * value, false, style = Stroke(width = 4f, cap = StrokeCap.Round))
            if (hasMod) drawArc(Green, 135f, 200f, false, topLeft = Offset(-3f, -3f), size = Size(size.width + 6f, size.height + 6f), style = Stroke(width = 2.5f))
        }
        Text(label, color = Color.LightGray, fontSize = 8.sp, maxLines = 1)
    }
}

@Composable
fun ModBadge(sourceId: String, label: String, color: Color, activeSource: String?, onSelect: (String?) -> Unit) {
    val selected = activeSource == sourceId
    Box(modifier = Modifier.background(if (selected) Green else color.copy(alpha = 0.25f), RoundedCornerShape(4.dp)).border(1.dp, if (selected) Green else color, RoundedCornerShape(4.dp)).clickable { onSelect(if (selected) null else sourceId) }.padding(horizontal = 5.dp, vertical = 2.dp)) {
        Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun ChipToggle(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Box(modifier = Modifier.background(if (active) color else BgDark, RoundedCornerShape(4.dp)).border(1.dp, color, RoundedCornerShape(4.dp)).clickable { onClick() }.padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}
