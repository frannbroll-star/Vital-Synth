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
                setModAmount(source, destination, modulation.optDouble("amount", 0.0).toFloat())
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
                        synth.params.forEach { (key, value) ->
                            when (value) {
                                is Number -> settings.put(key, value)
                                is Boolean -> settings.put(key, value)
                            }
                        }

                        val modulations = org.json.JSONArray()
                        synth.modulations.forEach { modulation ->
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
