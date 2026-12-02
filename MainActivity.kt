package com.vitalsynth

import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val BgDark = Color(0xFF14161D)
val CardBg = Color(0xFF1E212B)
val HeaderBg = Color(0xFF282C3A)
val Purple = Color(0xFFA855F7)
val Cyan = Color(0xFF38BDF8)
val Orange = Color(0xFFF97316)
val Green = Color(0xFF22C55E)

class MainActivity : ComponentActivity() {
    private val engine = VitalEngineWrapper()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start(this)
        setContent { VitalSynthScreen(engine) }
    }

    override fun onDestroy() {
        engine.stop()
        super.onDestroy()
    }
}

@Composable
fun VitalSynthScreen(engine: VitalEngineWrapper) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf("VOICE") }
    var showKeys by remember { mutableStateOf(true) }
    var isRecording by remember { mutableStateOf(false) }
    var baseOctave by remember { mutableIntStateOf(2) }
    var dragModSource by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(BgDark).padding(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp).background(HeaderBg, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SERVITAL", color = Cyan, fontWeight = FontWeight.Black, fontSize = 13.sp)
                Spacer(Modifier.width(10.dp))
                listOf("VOICE", "EFFECTS", "MATRIX", "ADVANCED").forEach { tab ->
                    val sel = activeTab == tab
                    Box(
                        modifier = Modifier.padding(horizontal = 3.dp)
                            .background(if (sel) Purple else Color.Transparent, RoundedCornerShape(4.dp))
                            .clickable { activeTab = tab }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text(tab, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }
            }
            if (dragModSource != null) {
                Text("MOD: ${dragModSource!!.uppercase()} (tocá perilla)", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.background(if (showKeys) Cyan.copy(alpha = 0.25f) else CardBg, RoundedCornerShape(4.dp))
                        .border(1.dp, Cyan, RoundedCornerShape(4.dp)).clickable { showKeys = !showKeys }.padding(horizontal = 8.dp, vertical = 3.dp)
                ) { Text(if (showKeys) "KEYS ON" else "KEYS OFF", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier.background(if (isRecording) Color(0xFFEF4444) else Color(0xFF7F1D1D), RoundedCornerShape(4.dp))
                        .clickable {
                            if (!isRecording) {
                                val cv = ContentValues().apply {
                                    put(MediaStore.Downloads.DISPLAY_NAME, "SerVital_${System.currentTimeMillis()}.wav")
                                    put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                                }
                                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                                val pfd = uri?.let { context.contentResolver.openFileDescriptor(it, "w") }
                                if (pfd != null && engine.startRecording(pfd)) {
                                    isRecording = true
                                    Toast.makeText(context, "Grabando WAV...", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                engine.stopRecording()
                                isRecording = false
                                Toast.makeText(context, "WAV guardado en Descargas", Toast.LENGTH_SHORT).show()
                            }
                        }.padding(horizontal = 8.dp, vertical = 3.dp)
                ) { Text(if (isRecording) "STOP .WAV" else "REC .WAV", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                "VOICE" -> VoiceTabAU(engine, dragModSource) { dragModSource = it }
                "EFFECTS" -> EffectsTabAU(engine)
                "MATRIX" -> MatrixTabAU(engine)
                "ADVANCED" -> AdvancedTabAU(engine)
            }
        }
        if (showKeys) {
            Spacer(Modifier.height(4.dp))
            PianoBarAU(baseOctave, { baseOctave = it.coerceIn(0, 6) }, { engine.noteOn(it, 0.9f) }, { engine.noteOff(it) })
        }
    }
}

@Composable
fun PianoBarAU(baseOctave: Int, onOctaveChange: (Int) -> Unit, onNoteOn: (Int) -> Unit, onNoteOff: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().height(54.dp).background(Color(0xFF0F1117), RoundedCornerShape(6.dp)).padding(3.dp)) {
        Column(modifier = Modifier.width(42.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("+OCT", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onOctaveChange(baseOctave + 1) })
            Text("C$baseOctave", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("-OCT", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onOctaveChange(baseOctave - 1) })
        }
        val baseMidi = (baseOctave + 1) * 12
        (0..24).forEach { off ->
            val midi = baseMidi + off
            val isBlack = (off % 12) in setOf(1, 3, 6, 8, 10)
            var pressed by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier.weight(if (isBlack) 0.75f else 1f).fillMaxHeight(if (isBlack) 0.65f else 1f).padding(horizontal = 1.dp)
                    .background(when { pressed -> Cyan; isBlack -> Color(0xFF1E222B); else -> Color(0xFFE2E8F0) }, RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                    .pointerInput(midi) {
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitPointerEvent().changes.any { it.pressed }
                                if (down && !pressed) { pressed = true; onNoteOn(midi) }
                                else if (!down && pressed) { pressed = false; onNoteOff(midi) }
                            }
                        }
                    }
            )
        }
    }
}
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
