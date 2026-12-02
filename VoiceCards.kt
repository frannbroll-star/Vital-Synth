package com.vitalsynth

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

@Composable
fun VoiceTabAU(engine: VitalEngineWrapper, dragModSource: String?, onSelectMod: (String?) -> Unit) {
    val wts = listOf("Analog_Basic_Shapes", "Basic Shapes", "Pure_Sine")
    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(modifier = Modifier.weight(2.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OscCardAU(Modifier.weight(1f), 1, "OSC 1", wts, 0, true, 0.85f, 0.57f, Purple, engine, dragModSource, onSelectMod)
                OscCardAU(Modifier.weight(1f), 2, "OSC 2", wts, 2, true, 0.0f, 0.0f, Cyan, engine, dragModSource, onSelectMod)
            }
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OscCardAU(Modifier.weight(1f), 3, "OSC 3", wts, 1, false, 0.7f, 0.0f, Orange, engine, dragModSource, onSelectMod)
                FilterMonoCardAU(Modifier.weight(1f), engine, dragModSource, onSelectMod)
            }
        }
        Column(modifier = Modifier.weight(1f).fillMaxHeight().background(CardBg, RoundedCornerShape(6.dp)).padding(6.dp), verticalArrangement = Arrangement.SpaceBetween) {
            var envIdx by remember { mutableIntStateOf(1) }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row { (1..3).forEach { i ->
                    Text("ENV $i", color = if (envIdx == i) Color.White else Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(if (envIdx == i) Purple else BgDark, RoundedCornerShape(4.dp)).clickable { envIdx = i }.padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.width(3.dp))
                } }
                ModBadge("env_$envIdx", "MOD ENV $envIdx", Purple, dragModSource, onSelectMod)
            }
            Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                VitalKnobAU("ATK", "env_${envIdx}_attack", 0.05f, Purple, engine, dragModSource, onSelectMod) { engine.setParameter("env_${envIdx}_attack", (it * 2f).pow(0.25f)) }
                VitalKnobAU("DEC", "env_${envIdx}_decay", 0.45f, Purple, engine, dragModSource, onSelectMod) { engine.setParameter("env_${envIdx}_decay", (it * 4f).pow(0.25f)) }
                VitalKnobAU("SUS", "env_${envIdx}_sustain", 0.8f, Purple, engine, dragModSource, onSelectMod)
                VitalKnobAU("REL", "env_${envIdx}_release", 0.25f, Purple, engine, dragModSource, onSelectMod) { engine.setParameter("env_${envIdx}_release", (it * 4f).pow(0.25f)) }
            }
            Divider(color = HeaderBg)
            var lfoIdx by remember { mutableIntStateOf(1) }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row { (1..4).forEach { i ->
                    Text("LFO $i", color = if (lfoIdx == i) Color.White else Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(if (lfoIdx == i) Cyan else BgDark, RoundedCornerShape(4.dp)).clickable { lfoIdx = i }.padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.width(3.dp))
                } }
                ModBadge("lfo_$lfoIdx", "MOD LFO $lfoIdx", Cyan, dragModSource, onSelectMod)
            }
            Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                VitalKnobAU("RATE", "lfo_${lfoIdx}_frequency", 0.4f, Cyan, engine, dragModSource, onSelectMod) { engine.setParameter("lfo_${lfoIdx}_frequency", -4f + it * 8f) }
                VitalKnobAU("PHASE", "lfo_${lfoIdx}_phase", 0f, Cyan, engine, dragModSource, onSelectMod)
                VitalKnobAU("SMOOTH", "lfo_${lfoIdx}_smooth", 0f, Cyan, engine, dragModSource, onSelectMod)
            }
            Divider(color = HeaderBg)
            Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                (1..4).forEach { m -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ModBadge("macro_control_$m", "M$m", Orange, dragModSource, onSelectMod)
                    VitalKnobAU("M$m", "macro_control_$m", 0f, Orange, engine, dragModSource, onSelectMod)
                } }
            }
        }
    }
}

@Composable
fun OscCardAU(modifier: Modifier, oscNum: Int, title: String, wts: List<String>, initWt: Int, initOn: Boolean, initLevel: Float, initFm: Float, accent: Color, engine: VitalEngineWrapper, dragModSource: String?, onSelectMod: (String?) -> Unit) {
    var enabled by remember { mutableStateOf(initOn) }
    var wtIdx by remember { mutableIntStateOf(initWt) }
    var wtPos by remember { mutableFloatStateOf(0f) }
    Column(modifier = modifier.fillMaxHeight().background(CardBg, RoundedCornerShape(6.dp)).padding(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(14.dp).background(if (enabled) accent else Color.DarkGray, RoundedCornerShape(3.dp)).clickable { enabled = !enabled; engine.setParameter("osc_${oscNum}_on", if (enabled) 1f else 0f) })
                Spacer(Modifier.width(5.dp)); Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("<", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { wtIdx = (wtIdx - 1 + wts.size) % wts.size; engine.loadWavetable(oscNum - 1, wts[wtIdx]) }.padding(horizontal = 4.dp))
                Text(wts[wtIdx].take(12), color = Color.LightGray, fontSize = 9.sp)
                Text(">", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { wtIdx = (wtIdx + 1) % wts.size; engine.loadWavetable(oscNum - 1, wts[wtIdx]) }.padding(horizontal = 4.dp))
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(34.dp).padding(vertical = 2.dp).background(BgDark, RoundedCornerShape(4.dp))) {
            val path = Path()
            for (x in 0..size.width.toInt() step 4) {
                val yNorm = sin((x / size.width) * 2f * PI.toFloat()) * (1f - wtPos) + (1f - 2f * ((x / size.width) % 1f)) * wtPos
                val py = size.height / 2f - yNorm * (size.height * 0.4f)
                if (x == 0) path.moveTo(0f, py) else path.lineTo(x.toFloat(), py)
            }
            drawPath(path, color = accent, style = Stroke(width = 2.5f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            VitalKnobAU("LVL", "osc_${oscNum}_level", initLevel, accent, engine, dragModSource, onSelectMod)
            VitalKnobAU("POS", "osc_${oscNum}_wave_frame", 0f, accent, engine, dragModSource, onSelectMod) { wtPos = it; engine.setParameter("osc_${oscNum}_wave_frame", it * 255f) }
            VitalKnobAU("TRANS", "osc_${oscNum}_transpose", 0.5f, accent, engine, dragModSource, onSelectMod) { engine.setParameter("osc_${oscNum}_transpose", ((it - 0.5f) * 96f).roundToInt().toFloat()) }
            VitalKnobAU("UNI", "osc_${oscNum}_unison_voices", 0f, accent, engine, dragModSource, onSelectMod) { engine.setParameter("osc_${oscNum}_unison_voices", 1f + (it * 15f).roundToInt()) }
            VitalKnobAU("DET", "osc_${oscNum}_unison_detune", 0.2f, accent, engine, dragModSource, onSelectMod)
            VitalKnobAU(if (oscNum == 1) "FM<-2" else "FM", "osc_${oscNum}_distortion_amount", initFm, Orange, engine, dragModSource, onSelectMod) { engine.setParameter("osc_${oscNum}_distortion_type", 7f); engine.setParameter("osc_${oscNum}_distortion_amount", it.pow(1.5f)) }
        }
    }
}
