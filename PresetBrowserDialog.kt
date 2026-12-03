package com.vitalsynth

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import java.io.File
import java.util.Locale

private data class BrowserPreset(
    val file: File,
    val name: String,
    val author: String,
    val style: String,
    val notes: String,
    val favorite: Boolean,
    val folder: String
)

private val presetFolders = listOf("ALL", "FAVORITES", "INIT", "USER", "FACTORY")
private val presetStyles = listOf("BASS", "LEAD", "KEYS", "PAD", "PERC", "SEQ", "SFX", "TEMPLATE")

private val ALL_VITAL_PARAMS = listOf(
    "osc_1_level", "osc_1_pan", "osc_1_transpose", "osc_1_tune", "osc_1_detune", "osc_1_phase", "osc_1_random_phase", "osc_1_distortion_type", "osc_1_distortion_amount", "osc_1_wavetable_position", "osc_1_spectral_unison", "osc_1_unison_detune", "osc_1_unison_voices", "osc_1_harmonic_spread",
    "osc_2_level", "osc_2_pan", "osc_2_transpose", "osc_2_tune", "osc_2_detune", "osc_2_phase", "osc_2_random_phase", "osc_2_distortion_type", "osc_2_distortion_amount", "osc_2_wavetable_position", "osc_2_spectral_unison", "osc_2_unison_detune", "osc_2_unison_voices", "osc_2_harmonic_spread",
    "osc_3_level", "osc_3_pan", "osc_3_transpose", "osc_3_tune", "osc_3_detune", "osc_3_phase", "osc_3_random_phase", "osc_3_distortion_type", "osc_3_distortion_amount", "osc_3_wavetable_position", "osc_3_spectral_unison", "osc_3_unison_detune", "osc_3_unison_voices", "osc_3_harmonic_spread",
    "filter_1_cutoff", "filter_1_resonance", "filter_1_drive", "filter_1_mix", "filter_1_model", "filter_1_aux", "filter_2_cutoff", "filter_2_resonance", "filter_2_drive", "filter_2_mix", "filter_2_model", "filter_2_aux",
    "env_1_attack", "env_1_decay", "env_1_sustain", "env_1_release", "env_2_attack", "env_2_decay", "env_2_sustain", "env_2_release", "env_3_attack", "env_3_decay", "env_3_sustain", "env_3_release", "env_4_attack", "env_4_decay", "env_4_sustain", "env_4_release", "env_5_attack", "env_5_decay", "env_5_sustain", "env_5_release", "env_6_attack", "env_6_decay", "env_6_sustain", "env_6_release",
    "lfo_1_delay", "lfo_1_fade", "lfo_1_frequency", "lfo_1_smooth", "lfo_2_delay", "lfo_2_fade", "lfo_2_frequency", "lfo_2_smooth", "lfo_3_delay", "lfo_3_fade", "lfo_3_frequency", "lfo_3_smooth", "lfo_4_delay", "lfo_4_fade", "lfo_4_frequency", "lfo_4_smooth", "lfo_5_delay", "lfo_5_fade", "lfo_5_frequency", "lfo_5_smooth", "lfo_6_delay", "lfo_6_fade", "lfo_6_frequency", "lfo_6_smooth", "lfo_7_delay", "lfo_7_fade", "lfo_7_frequency", "lfo_7_smooth", "lfo_8_delay", "lfo_8_fade", "lfo_8_frequency", "lfo_8_smooth",
    "random_1_smooth", "random_1_rate", "random_2_smooth", "random_2_rate", "random_3_smooth", "random_3_rate", "random_4_smooth", "random_4_rate",
    "sample_level", "sample_pitch", "sample_fine", "sample_pan", "sample_phase", "sample_keytrack", "sample_random_phase", "sample_loop", "sample_destination", "sample_on",
    "chorus_mix", "chorus_time", "chorus_feedback", "chorus_rate", "chorus_depth", "compressor_mix", "compressor_attack", "compressor_release", "compressor_threshold", "compressor_ratio", "compressor_gain", "delay_mix", "delay_time", "delay_feedback", "delay_filter", "distortion_mix", "distortion_drive", "distortion_type", "eq_low", "eq_mid", "eq_high", "eq_mix", "filter_fx_cutoff", "filter_fx_resonance", "filter_fx_mix", "flanger_mix", "flanger_time", "flanger_feedback", "flanger_rate", "flanger_depth", "phaser_mix", "phaser_frequency", "phaser_feedback", "phaser_rate", "phaser_depth", "reverb_mix", "reverb_time", "reverb_pre_delay", "reverb_size", "reverb_damping", "volume", "polyphony", "legato", "portamento_time", "oversampling"
)

/**
 * Extensión compatible con la API SynthEngine entregada en el proyecto.
 *
 * La versión adjunta de VitalEngineWrapper todavía no expone una carga integral
 * de presets .vital. Este fallback aplica los parámetros numéricos de settings.
 * Para restaurar también LFOs y modulaciones, hay que conectar aquí los métodos
 * JNI loadModulationsAndLFOsFromPresetJSON que ya existen en jni_bridge.cpp.
 */
fun SynthEngine.loadPresetFromJSON(json: String): Boolean {
    return try {
        val root = JSONObject(json)
        val settings = root.optJSONObject("settings") ?: root
        val keys = settings.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = settings.opt(key)
            when (value) {
                is Number -> setParam(key, value.toFloat())
                is Boolean -> setParam(key, if (value) 1f else 0f)
            }
        }

        // Restore active modulation routings after the base parameter values.
        root.optJSONArray("modulations")?.let { modulations ->
            for (i in 0 until modulations.length()) {
                val modulation = modulations.optJSONObject(i) ?: continue
                val source = modulation.optString("source")
                val destination = modulation.optString("destination")
                if (source.isBlank() || destination.isBlank()) continue
                setModulation(source, destination, engineModAmount(modulation.optDouble("amount", 0.0).toFloat(), destination))
            }
        }
        true
    } catch (_: Throwable) {
        false
    }
}

@Composable
fun PresetBrowserDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val synth = LocalSynth.current
    val presetDir = remember { File(context.filesDir, "presets").apply { mkdirs() } }

    var folder by remember { mutableStateOf("ALL") }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<BrowserPreset?>(null) }
    var presets by remember { mutableStateOf(emptyList<BrowserPreset>()) }
    var presetName by remember { mutableStateOf("") }
    var saveDialog by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun readPreset(file: File): BrowserPreset? = try {
        val json = JSONObject(file.readText())
        val settings = json.optJSONObject("settings") ?: JSONObject()
        val name = json.optString("name", file.nameWithoutExtension)
        val author = json.optString("author", settings.optString("author", ""))
        val style = json.optString("style", settings.optString("style", ""))
        val notes = json.optString("comments", json.optString("notes", ""))
        val isFactory = file.parentFile?.name.equals("factory", true)
        BrowserPreset(
            file, name, author, style.uppercase(Locale.ROOT), notes,
            file.nameWithoutExtension in context.getSharedPreferences("preset_browser", 0)
                .getStringSet("favorites", emptySet()).orEmpty(),
            if (name.equals("Init", true)) "INIT" else if (isFactory) "FACTORY" else "USER"
        )
    } catch (_: Throwable) {
        null
    }

    fun refresh() {
        presets = presetDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("vital", true) }
            .mapNotNull(::readPreset)
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
        if (selected != null) selected = presets.firstOrNull { it.file == selected?.file }
    }

    LaunchedEffect(Unit) { refresh() }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val displayName = context.contentResolver.query(
                    uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: "Imported_${System.currentTimeMillis()}.vital"
                val safeName = displayName.substringAfterLast('/').substringAfterLast('\\')
                    .let { if (it.endsWith(".vital", true)) it else "$it.vital" }
                val target = File(presetDir, safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: error("No se pudo abrir el archivo")
                refresh()
                selected = presets.firstOrNull { it.file == target } ?: readPreset(target)
                status = "PRESET IMPORTADO"
            }.onFailure { status = "ERROR AL IMPORTAR: ${it.message ?: "archivo inválido"}" }
        }
    }

    val visiblePresets = presets.filter { preset ->
        val matchesFolder = when (folder) {
            "ALL" -> true
            "FAVORITES" -> preset.favorite
            else -> preset.folder == folder
        }
        val query = search.trim()
        matchesFolder && (query.isEmpty() ||
            preset.name.contains(query, true) || preset.author.contains(query, true))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Panel(
            modifier = modifier
                .fillMaxWidth(0.97f)
                .fillMaxHeight(0.88f)
        ) {
            Column(
                Modifier.fillMaxSize().background(VC.background).padding(10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().height(34.dp)
                        .background(VC.headerBg).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt("PRESETS", size = 12f, color = VC.bodyText, letterSpacing = 2f)
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(3.dp))
                            .background(VC.bodyHeading).tap(onDismiss),
                        contentAlignment = Alignment.Center
                    ) { Txt("X", size = 12f, color = VC.bodyText) }
                }

                Spacer(Modifier.height(8.dp))

                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // FOLDERS
                    Column(
                        Modifier.width(132.dp).fillMaxHeight()
                            .background(VC.body).padding(7.dp)
                    ) {
                        Txt("FOLDERS", size = 8f, color = VC.labelText, letterSpacing = 1.4f)
                        Spacer(Modifier.height(8.dp))
                        presetFolders.forEach { item ->
                            val count = when (item) {
                                "ALL" -> presets.size
                                "FAVORITES" -> presets.count { it.favorite }
                                else -> presets.count { it.folder == item }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (folder == item) VC.bodyHeading else Color.Transparent)
                                    .tap { folder = item },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Txt(
                                    item, size = 8f,
                                    color = if (folder == item) VC.accent else VC.bodyText,
                                    modifier = Modifier.weight(1f).padding(horizontal = 7.dp, vertical = 8.dp)
                                )
                                Txt("$count", size = 7f, color = VC.labelText,
                                    modifier = Modifier.padding(end = 7.dp))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Txt("LOCAL PRESETS", size = 6.5f, color = VC.labelText)
                    }

                    // CENTER LIST
                    Column(
                        Modifier.weight(1.25f).fillMaxHeight()
                            .background(VC.body).padding(8.dp)
                    ) {
                        Txt("SEARCH", size = 7f, color = VC.labelText, letterSpacing = 1.2f)
                        Spacer(Modifier.height(4.dp))
                        BasicTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = VC.bodyText, fontSize = 10.sp
                            ),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp))
                                .background(VC.widgetBg).padding(9.dp),
                            decorationBox = { inner ->
                                Box {
                                    if (search.isEmpty()) Txt("Search name or author…", 9f, VC.labelText)
                                    inner()
                                }
                            }
                        )
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt("PRESET NAME", 7f, VC.labelText, modifier = Modifier.weight(1f))
                            Txt("${visiblePresets.size} PRESETS", 7f, VC.labelText)
                        }
                        Spacer(Modifier.height(4.dp))
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            visiblePresets.forEach { preset ->
                                val active = selected?.file == preset.file
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(if (active) VC.bodyHeading else VC.widgetBg)
                                        .border(1.dp, if (active) VC.accent.copy(alpha = .55f) else VC.panelEdge,
                                            RoundedCornerShape(3.dp))
                                        .tap { selected = preset }
                                        .padding(horizontal = 7.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Txt(preset.name, 9f,
                                        color = if (active) VC.accent else VC.bodyText,
                                        modifier = Modifier.weight(1f))
                                    Txt(preset.author.ifBlank { preset.folder }, 7f, VC.labelText,
                                        modifier = Modifier.width(72.dp), align = TextAlign.End)
                                    Spacer(Modifier.width(7.dp))
                                    Txt(
                                        if (preset.favorite) "★" else "☆", 13f,
                                        color = if (preset.favorite) VC.gold else VC.labelText,
                                        modifier = Modifier.tap {
                                            val prefs = context.getSharedPreferences("preset_browser", 0)
                                            val favorites = prefs.getStringSet("favorites", emptySet())
                                                .orEmpty().toMutableSet()
                                            if (!favorites.add(preset.file.nameWithoutExtension))
                                                favorites.remove(preset.file.nameWithoutExtension)
                                            prefs.edit().putStringSet("favorites", favorites).apply()
                                            refresh()
                                        }
                                    )
                                }
                            }
                            if (visiblePresets.isEmpty()) {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    Txt("NO PRESETS FOUND", 8f, VC.labelText)
                                }
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("IMPORT .VITAL", false, VC.accent, modifier = Modifier.weight(1f),
                                size = 7f, onClick = { importLauncher.launch(arrayOf("*/*")) })
                            Chip("SAVE PRESET", false, VC.gold, modifier = Modifier.weight(1f),
                                size = 7f, onClick = {
                                    presetName = synth.patchName.ifBlank { "New Preset" }
                                    saveDialog = true
                                })
                        }
                    }

                    // RIGHT DETAILS
                    Column(
                        Modifier.weight(0.9f).fillMaxHeight()
                            .background(VC.body).padding(9.dp)
                    ) {
                        Txt("PRESET DETAILS", 8f, VC.labelText, letterSpacing = 1.2f)
                        Spacer(Modifier.height(9.dp))
                        Txt(selected?.name ?: "NO PRESET SELECTED", 11f, VC.bodyText, maxLines = 2)
                        Spacer(Modifier.height(12.dp))
                        Txt("STYLE", 7f, VC.labelText, letterSpacing = 1.2f)
                        Spacer(Modifier.height(6.dp))
                        var chosenStyle by remember(selected?.file) {
                            mutableStateOf(selected?.style?.takeIf { it in presetStyles } ?: "BASS")
                        }
                        presetStyles.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                pair.forEach { style ->
                                    Chip(style, chosenStyle == style, VC.accent,
                                        modifier = Modifier.weight(1f), size = 7f, padH = 3.dp,
                                        onClick = { chosenStyle = style })
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Txt("AUTHOR / NOTES", 7f, VC.labelText, letterSpacing = 1.1f)
                        Spacer(Modifier.height(5.dp))
                        Column(
                            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(3.dp))
                                .background(VC.widgetBg).padding(8.dp)
                        ) {
                            Txt(selected?.author ?: "—", 8f, VC.bodyText)
                            Spacer(Modifier.height(7.dp))
                            Txt(selected?.notes?.ifBlank { "No notes" } ?: "Select a preset to view details.",
                                8f, VC.labelText, weight = FontWeight.Normal, maxLines = 12)
                        }
                        Spacer(Modifier.height(8.dp))
                        Chip(
                            "LOAD", selected != null, VC.accent,
                            modifier = Modifier.fillMaxWidth(), size = 10f, padV = 9.dp,
                            onClick = {
                                selected?.let { preset ->
                                    val ok = runCatching {
                                        synth.engine.loadPresetFromJSON(preset.file.readText())
                                    }.getOrDefault(false)
                                    if (ok) {
                                        synth.patchName = preset.name
                                        status = "LOADED: ${preset.name}"
                                        onDismiss()
                                    } else status = "ERROR AL CARGAR PRESET"
                                }
                            }
                        )
                    }
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Txt(status, 7f, VC.accent, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (saveDialog) {
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            containerColor = VC.body,
            title = { Txt("SAVE PRESET", 11f, VC.bodyText) },
            text = {
                Column {
                    Txt("PRESET NAME", 7f, VC.labelText)
                    Spacer(Modifier.height(5.dp))
                    BasicTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = VC.bodyText, fontSize = 12.sp),
                        modifier = Modifier.fillMaxWidth().background(VC.widgetBg).padding(10.dp)
                    )
                }
            },
            confirmButton = {
                Chip("SAVE", true, VC.accent, onClick = {
                    val clean = presetName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    if (clean.isNotEmpty()) {
                        val settings = JSONObject()
                        ALL_VITAL_PARAMS.forEach { key ->
                            settings.put(key, synth.f(key))
                        }

                        val modulations = org.json.JSONArray()
                        synth.modsByDest.values.flatten().forEach { modulation ->
                            modulations.put(JSONObject().apply {
                                put("source", modulation.source)
                                put("destination", modulation.destination)
                                put("amount", modulation.amount)
                            })
                        }

                        val json = JSONObject().apply {
                            put("name", clean)
                            put("author", "")
                            put("comments", "")
                            put("settings", settings)
                            put("modulations", modulations)
                        }
                        val file = File(presetDir, "$clean.vital")
                        file.writeText(json.toString(2))
                        status = "SAVED: $clean"
                        saveDialog = false
                        refresh()
                        selected = presets.firstOrNull { it.file == file } ?: readPreset(file)
                    }
                })
            },
            dismissButton = {
                Chip("CANCEL", false, VC.accentDim, onClick = { saveDialog = false })
            }
        )
    }
}
