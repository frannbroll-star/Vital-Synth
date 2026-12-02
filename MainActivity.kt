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
