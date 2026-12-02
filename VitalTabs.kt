package com.servital.synth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

// ═════════════════════════════════════════════════════════════════════════════
//  Engine bridge
// ═════════════════════════════════════════════════════════════════════════════

/**
 * What the screens need from the engine. Parameter names are the raw Vital control names
 * (`osc_1_level`, `filter_1_cutoff`, …); `oscIndex` is 0-based (0 = OSC 1).
 */
interface VitalEngineBridge {
    fun setParam(name: String, value: Float)

    /** Routes [source] (`lfo_1`, `env_2`, `macro_control_1`, `random_1`) into [dest]. Amount is bipolar -1…+1. */
    fun connectMod(source: String, dest: String, amount: Float)

    /** [fileName] is the asset name, e.g. `Analog_Basic_Shapes.vitaltable`. Should not block the UI thread. */
    fun loadWavetable(oscIndex: Int, fileName: String)

    /** PANIC button. */
    fun allNotesOff() {}

    /** PITCH wheel, -1…+1 (springs back to 0). Not a parameter: implement it with the engine's pitch-wheel call. */
    fun setPitchWheel(value: Float) {}

    /** MOD wheel, 0…1. Not a parameter: implement it with the engine's mod-wheel call. */
    fun setModWheel(value: Float) {}
}

// ═════════════════════════════════════════════════════════════════════════════
//  Formatting helpers
// ═════════════════════════════════════════════════════════════════════════════

private val WAVETABLE_FILES = listOf(
    "Analog_Basic_Shapes.vitaltable",
    "Basic Shapes.vitaltable",
    "Pure_Sine.vitaltable"
)

private fun pct(v: Float) = "${(v * 100f).roundToInt()}%"

private fun signedPct(v: Float): String {
    val p = (v * 100f).roundToInt()
    return if (p > 0) "+$p%" else "$p%"
}

private fun panText(v: Float): String {
    val p = (abs(v) * 100f).roundToInt()
    return when {
        p == 0 -> "C"
        v < 0f -> "L$p"
        else -> "R$p"
    }
}

private fun semis(v: Float): String {
    val s = v.roundToInt()
    return (if (s > 0) "+$s" else "$s") + " st"
}

private fun cents(v: Float): String {
    val c = (v * 100f).roundToInt()
    return (if (c > 0) "+$c" else "$c") + " ct"
}

private fun noteHz(note: Float): String {
    val hz = (440.0 * 2.0.pow((note - 69.0) / 12.0)).coerceIn(20.0, 20000.0)
    return if (hz < 999.5) "${hz.roundToInt()} Hz" else String.format(Locale.US, "%.1f kHz", hz / 1000.0)
}

private fun log2Hz(v: Float) = String.format(Locale.US, "%.2f Hz", 2.0.pow(v.toDouble()))

private fun envTime(raw: Float): String {
    val sec = raw.toDouble().pow(4.0)
    return if (sec < 1.0) "${(sec * 1000.0).roundToInt()} ms" else String.format(Locale.US, "%.2f s", sec)
}

private fun dbText(v: Float) = String.format(Locale.US, "%+.1f dB", v)
private fun plain(v: Float) = String.format(Locale.US, "%.2f", v)
private fun intText(v: Float) = v.roundToInt().toString()

private fun isModulatable(paramId: String): Boolean =
    !(paramId.startsWith("macro_control_") || paramId.startsWith("mod_amount:") ||
        paramId.startsWith("env_") || paramId.startsWith("lfo_") ||
        paramId == "polyphony" || paramId == "pitch_bend_range")

// ═════════════════════════════════════════════════════════════════════════════
//  Small private widgets
// ═════════════════════════════════════════════════════════════════════════════

/** Vertical wheel (PITCH springs back to centre, MOD stays where it is left). */
@SuppressLint("ClickableViewAccessibility")
private class WheelView(
    context: Context,
    private val label: String,
    private val bipolar: Boolean,
    private val springBack: Boolean,
    private val accent: Int,
    private val onValue: (Float) -> Unit
) : View(context) {

    private val d = resources.displayMetrics.density
    private var norm = if (bipolar) 0.5f else 0f          // 0 = bottom, 1 = top
    private val box = RectF()
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.CARD }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.TRACK }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 10f * d
        typeface = Typeface.DEFAULT_BOLD; color = VitalPalette.TEXT_DIM
    }

    private fun top() = 10f * d
    private fun bottom() = height - 26f * d

    override fun onDraw(canvas: Canvas) {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, 12f * d, 12f * d, cardPaint)
        val cx = width / 2f
        box.set(cx - 3f * d, top(), cx + 3f * d, bottom())
        canvas.drawRoundRect(box, 3f * d, 3f * d, trackPaint)
        val y = bottom() - norm * (bottom() - top())
        box.set(6f * d, y - 9f * d, width - 6f * d, y + 9f * d)
        canvas.drawRoundRect(box, 6f * d, 6f * d, thumbPaint)
        canvas.drawText(label, cx, height - 8f * d, textPaint)
    }

    private fun setFromY(y: Float) {
        norm = ((bottom() - y) / (bottom() - top())).coerceIn(0f, 1f)
        invalidate()
        onValue(if (bipolar) norm * 2f - 1f else norm)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                setFromY(e.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (springBack) {
                    norm = if (bipolar) 0.5f else 0f
                    invalidate()
                    onValue(if (bipolar) 0f else 0f)
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}

/** `<  name  >` selector. */
private class StepSelector(
    context: Context,
    private val items: List<String>,
    initialIndex: Int,
    private val onChange: (Int) -> Unit
) : LinearLayout(context) {

    var index: Int = initialIndex.coerceIn(0, items.size - 1)
        private set

    private val d = resources.displayMetrics.density
    private val nameView: TextView

    init {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(VitalPalette.BACKGROUND)
            cornerRadius = 10f * d
            setStroke((1.5f * d).roundToInt(), VitalPalette.TRACK)
        }

        fun arrow(text: String, step: Int) = TextView(context).apply {
            this.text = text
            setTextColor(VitalPalette.VIOLET)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding((12f * d).roundToInt(), 0, (12f * d).roundToInt(), 0)
            setOnClickListener { setIndex((index + step + items.size) % items.size, true) }
        }

        nameView = TextView(context).apply {
            setTextColor(VitalPalette.TEXT)
            textSize = 12f
            gravity = Gravity.CENTER
            setSingleLine(true)
            text = items[index]
        }
        addView(arrow("<", -1), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (36f * d).roundToInt()))
        addView(nameView, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(arrow(">", 1), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (36f * d).roundToInt()))
    }

    fun setIndex(i: Int, notify: Boolean) {
        index = i.coerceIn(0, items.size - 1)
        nameView.text = items[index]
        if (notify) onChange(index)
    }
}

// ═════════════════════════════════════════════════════════════════════════════
//  VitalTabsView — VOICE / EFFECTS / MATRIX / ADVANCED (landscape)
// ═════════════════════════════════════════════════════════════════════════════

/**
 * Four landscape screens built on VitalControls.kt. The view asks its Activity for landscape
 * when attached. Initial values are pushed to the engine once, on the first attach
 * (or any time with [pushAllToEngine]).
 */
class VitalTabsView(
    context: Context,
    private val bridge: VitalEngineBridge
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * d).roundToInt()

    private val pushers = ArrayList<() -> Unit>()
    private val modTargets = LinkedHashMap<String, String>()              // paramId → display
    private val activeRoutes = LinkedHashMap<Pair<String, String>, Float>() // (source, dest) → amount
    private var internalChange = false
    private var pushedOnce = false

    // voice state shared by the MONO switch and the ADVANCED polyphony control
    private var poly = 8
    private var mono = false

    private val pages = ArrayList<View>()
    private val tabButtons = ArrayList<TextView>()
    private lateinit var matrixList: LinearLayout

    private val dropHandler: (String, String, Float) -> Unit = { source, dest, amount ->
        if (isModulatable(dest)) {
            bridge.connectMod(source, dest, amount)
        } else {
            ModulationRegistry.removeModulation(source, dest)          // not a valid destination
        }
    }

    private val routeListener = object : ModulationRegistry.Listener {
        override fun onModulationChanged(connection: ModConnection, removed: Boolean) {
            val key = connection.sourceId to connection.paramId
            if (removed) activeRoutes.remove(key) else activeRoutes[key] = connection.amount
            if (!internalChange) refreshMatrix()
        }
    }

    init {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(VitalPalette.BACKGROUND)

        val voice = buildVoicePage()
        val fx = buildEffectsPage()
        val advanced = buildAdvancedPage()
        val matrix = buildMatrixPage()          // after the others: it needs every modulation target
        pages.addAll(listOf(voice, fx, matrix, advanced))

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(VitalPalette.CARD)
        }
        val names = listOf("VOICE", "EFFECTS", "MATRIX", "ADVANCED")
        for ((i, n) in names.withIndex()) {
            val tab = tabButton(n) { showPage(i) }
            tabButtons.add(tab)
            bar.addView(tab, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42f)))

        val content = FrameLayout(context)
        for (p in pages) content.addView(p, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        showPage(0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ModulationRegistry.addListener(routeListener)
        if (!pushedOnce) {
            pushedOnce = true
            pushAllToEngine()
        }
    }

    override fun onDetachedFromWindow() {
        ModulationRegistry.removeListener(routeListener)
        super.onDetachedFromWindow()
    }

    /** Sends every control's current value (and the wavetables) to the engine. */
    fun pushAllToEngine() {
        for (p in pushers) p()
    }

    // ── Tabs ─────────────────────────────────────────────────────────────────

    private fun tabButton(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setOnClickListener { onClick() }
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        tab.setTextColor(if (selected) Color.WHITE else VitalPalette.TEXT_DIM)
        tab.setBackgroundColor(if (selected) VitalPalette.VIOLET.withAlpha(90) else Color.TRANSPARENT)
    }

    private fun Int.withAlpha(alpha: Int): Int =
        Color.argb(alpha, Color.red(this), Color.green(this), Color.blue(this))

    private fun showPage(index: Int) {
        for ((i, p) in pages.withIndex()) p.visibility = if (i == index) View.VISIBLE else View.GONE
        for ((i, t) in tabButtons.withIndex()) styleTab(t, i == index)
        if (index == 2) refreshMatrix()
    }

    // ── Builders shared by the pages ─────────────────────────────────────────

    private fun roundBg(color: Int, radius: Float = 14f) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * d
    }

    private fun card(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg(VitalPalette.CARD.let { Color.argb(255, Color.red(it) - 6, Color.green(it) - 6, Color.blue(it) - 6) })
        setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
    }

    private fun cardParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(6f), dp(5f), dp(6f), dp(5f)) }

    private fun title(text: String, color: Int = VitalPalette.TEXT) = TextView(context).apply {
        this.text = text
        setTextColor(color)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun hint(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(VitalPalette.TEXT_DIM)
        textSize = 11f
    }

    private fun knobRow(vararg views: View): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (v in views) row.addView(v, LinearLayout.LayoutParams(0, dp(128f), 1f))
        return row
    }

    /** Knob whose engine value is `min + norm * (max - min)` (rounded when [integer]). */
    private fun linearKnob(
        section: String, param: String, label: String,
        min: Float, max: Float, def: Float,
        integer: Boolean = false, target: Boolean = true,
        fmt: (Float) -> String
    ): VitalKnob {
        val span = max - min
        fun valueOf(norm: Float): Float {
            val v = min + norm * span
            return if (integer) v.roundToInt().toFloat() else v
        }
        val knob = VitalKnob(
            context, param, label, ((def - min) / span).coerceIn(0f, 1f),
            formatter = { fmt(valueOf(it)) },
            onValueChanged = { bridge.setParam(param, valueOf(it)) }
        )
        pushers.add { bridge.setParam(param, valueOf(knob.norm)) }
        if (target) modTargets[param] = "$section $label"
        return knob
    }

    private fun toggle(
        param: String, label: String, def: Boolean,
        accent: Int = VitalPalette.VIOLET, onChange: ((Boolean) -> Unit)? = null
    ): VitalToggleButton {
        val t = VitalToggleButton(context, label, def, accent) { on ->
            bridge.setParam(param, if (on) 1f else 0f)
            onChange?.invoke(on)
        }
        pushers.add { bridge.setParam(param, if (t.isOn) 1f else 0f) }
        return t
    }

    private fun actionButton(text: String, color: Int, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        background = GradientDrawable().apply {
            setColor(Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)))
            cornerRadius = 12f * d
            setStroke(dp(1.5f), color)
        }
        setOnClickListener { onClick() }
    }

    private fun scroll(child: View): ScrollView = ScrollView(context).apply {
        isFillViewport = false
        addView(child, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun applyPolyphony() {
        bridge.setParam("polyphony", if (mono) 1f else poly.toFloat())
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  1. VOICE
    // ═════════════════════════════════════════════════════════════════════════

    private fun buildVoicePage(): View {
        val page = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        // ── left: MACRO 1..4 + PITCH / MOD wheels
        val macroCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (i in 1..4) {
            val chip = ModSourceChip(context, ModSourceType.MACRO, i, onModDropped = dropHandler)
            val knob = linearKnob("MACRO $i", "macro_control_$i", "MACRO $i", 0f, 1f, 0f,
                target = false) { pct(it) }
            val cell = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            cell.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36f))
                .apply { setMargins(dp(4f), dp(4f), dp(4f), dp(2f)) })
            cell.addView(knob, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(128f))
                .apply { setMargins(dp(4f), 0, dp(4f), dp(4f)) })
            macroCol.addView(cell)
        }
        val wheels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val pitch = WheelView(context, "PITCH", bipolar = true, springBack = true,
            accent = VitalPalette.VIOLET) { bridge.setPitchWheel(it) }
        val mod = WheelView(context, "MOD", bipolar = false, springBack = false,
            accent = VitalPalette.CYAN) { bridge.setModWheel(it) }
        wheels.addView(pitch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            .apply { setMargins(dp(4f), dp(6f), dp(3f), dp(6f)) })
        wheels.addView(mod, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            .apply { setMargins(dp(3f), dp(6f), dp(4f), dp(6f)) })

        val left = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        left.addView(scroll(macroCol), LinearLayout.LayoutParams(dp(112f), ViewGroup.LayoutParams.MATCH_PARENT))
        left.addView(wheels, LinearLayout.LayoutParams(dp(88f), ViewGroup.LayoutParams.MATCH_PARENT))
        page.addView(left, LinearLayout.LayoutParams(dp(200f), ViewGroup.LayoutParams.MATCH_PARENT))

        // ── centre: OSC 1..3, SMP, FILTER 1 & 2, VOICES / MONO
        val centre = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (n in 1..3) centre.addView(oscSection(n), cardParams())
        centre.addView(sampleSection(), cardParams())
        for (n in 1..2) centre.addView(filterSection(n), cardParams())
        centre.addView(voicesSection(), cardParams())
        page.addView(scroll(centre), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        // ── right: ENV / LFO tabs
        page.addView(modulatorPanel(), LinearLayout.LayoutParams(dp(300f), ViewGroup.LayoutParams.MATCH_PARENT))
        return page
    }

    private fun oscSection(n: Int): View {
        val box = card()
        val defaultWave = when (n) { 1 -> 0; 2 -> 2; else -> 1 }
        val section = "OSC $n"

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // OSC 2 starts ON (level 0) so that FM <- OSC 2 on OSC 1 has a modulator running.
        val on = toggle("osc_${n}_on", section, n <= 2)
        header.addView(on, LinearLayout.LayoutParams(dp(96f), dp(40f)))

        val selector = StepSelector(context, WAVETABLE_FILES.map { it.substringBeforeLast('.') }, defaultWave) {
            bridge.loadWavetable(n - 1, WAVETABLE_FILES[it])
        }
        pushers.add { bridge.loadWavetable(n - 1, WAVETABLE_FILES[selector.index]) }
        header.addView(selector, LinearLayout.LayoutParams(dp(240f), dp(36f)).apply { leftMargin = dp(10f) })

        val fmSource = if (n == 1) "OSC 2" else "OSC 1"
        header.addView(hint("DISTORT/FM = FM <- $fmSource (mode 7)"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { leftMargin = dp(12f) })
        box.addView(header)

        val level = linearKnob(section, "osc_${n}_level", "LEVEL", 0f, 1f, if (n == 1) 0.8f else 0f) { pct(it) }
        val pan = linearKnob(section, "osc_${n}_pan", "PAN", -1f, 1f, 0f) { panText(it) }
        val transpose = linearKnob(section, "osc_${n}_transpose", "TRANSPOSE", -48f, 48f, 0f,
            integer = true) { semis(it) }
        val tune = linearKnob(section, "osc_${n}_tune", "TUNE", -1f, 1f, 0f) { cents(it) }
        val wtPos = linearKnob(section, "osc_${n}_wave_frame", "WT POS", 0f, 255f, 0f,
            integer = true) { intText(it) }
        val voices = linearKnob(section, "osc_${n}_unison_voices", "UNISON VOICES", 1f, 16f, 1f,
            integer = true) { intText(it) }
        val detune = linearKnob(section, "osc_${n}_unison_detune", "UNISON DETUNE", 0f, 10f, 4.472f) { plain(it) }
        val blend = linearKnob(section, "osc_${n}_unison_blend", "UNISON BLEND", 0f, 1f, 0.8f) { pct(it) }
        val phase = linearKnob(section, "osc_${n}_phase", "PHASE", 0f, 1f, 0.5f) { pct(it) }
        val spectral = linearKnob(section, "osc_${n}_spectral_morph_amount", "SPECTRAL", 0f, 1f, 0.5f) { pct(it) }

        // DISTORT/FM: mode 7 (FM <- OSC), amount curve x^1.5, OSC 1 starts at 57 %
        val paramId = "osc_${n}_distortion_amount"
        val fm = VitalKnob(
            context, paramId, "DISTORT/FM", if (n == 1) 0.57f else 0f,
            formatter = { pct(it) },
            onValueChanged = { x -> bridge.setParam(paramId, x.pow(1.5f)) }
        )
        modTargets[paramId] = "$section DISTORT/FM"
        pushers.add {
            bridge.setParam("osc_${n}_distortion_type", 7f)
            bridge.setParam(paramId, fm.norm.pow(1.5f))
        }

        box.addView(knobRow(level, pan, transpose, tune, wtPos, voices))
        box.addView(knobRow(detune, blend, phase, spectral, fm, View(context)))
        return box
    }

    private fun sampleSection(): View {
        val box = card()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(toggle("sample_on", "SMP", false), LinearLayout.LayoutParams(dp(96f), dp(40f)))
        header.addView(toggle("sample_loop", "LOOP", true), LinearLayout.LayoutParams(dp(96f), dp(40f))
            .apply { leftMargin = dp(10f) })
        box.addView(header)
        box.addView(knobRow(
            linearKnob("SMP", "sample_level", "LEVEL", 0f, 1f, 0.7071f) { pct(it) },
            linearKnob("SMP", "sample_pan", "PAN", -1f, 1f, 0f) { panText(it) },
            linearKnob("SMP", "sample_transpose", "TRANSPOSE", -48f, 48f, 0f, integer = true) { semis(it) },
            View(context), View(context), View(context)
        ))
        return box
    }

    private fun filterSection(n: Int): View {
        val box = card()
        val section = "FILTER $n"
        box.addView(toggle("filter_${n}_on", section, n == 1, VitalPalette.CYAN),
            LinearLayout.LayoutParams(dp(110f), dp(40f)))
        val cutoffDefault = 100f
        box.addView(knobRow(
            linearKnob(section, "filter_${n}_cutoff", "CUTOFF", 15.51318f, 136f, cutoffDefault) { noteHz(it) },
            linearKnob(section, "filter_${n}_resonance", "RES", 0f, 1f, 0.10f) { pct(it) },
            linearKnob(section, "filter_${n}_drive", "DRIVE", 0f, 20f, 0f) { dbText(it) },
            linearKnob(section, "filter_${n}_blend", "BLEND", 0f, 2f, 0f) { plain(it) },
            linearKnob(section, "filter_${n}_keytrack", "KEYTRACK", -1f, 1f, 0f) { signedPct(it) },
            View(context)
        ))
        return box
    }

    private fun voicesSection(): View {
        val box = card()
        box.addView(title("VOICES / MONO"))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // MONO active → polyphony = 1f, off → the polyphony value (8f by default)
        val monoSwitch = VitalToggleButton(context, "MONO", false, VitalPalette.ORANGE) { on ->
            mono = on
            applyPolyphony()
        }
        pushers.add { applyPolyphony() }
        row.addView(monoSwitch, LinearLayout.LayoutParams(dp(100f), dp(40f)))
        row.addView(toggle("legato", "LEGATO", false, VitalPalette.ORANGE),
            LinearLayout.LayoutParams(dp(100f), dp(40f)).apply { leftMargin = dp(10f) })
        row.addView(
            linearKnob("VOICE", "portamento_time", "GLIDE", 0f, 1f, 0f, target = false) { pct(it) },
            LinearLayout.LayoutParams(dp(110f), dp(128f)).apply { leftMargin = dp(16f) }
        )
        box.addView(row)
        return box
    }

    // ── ENV 1..6 / LFO 1..8 ─────────────────────────────────────────────────

    private fun modulatorPanel(): View {
        val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val envGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val lfoGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val envTab = tabButton("ENV") {}
        val lfoTab = tabButton("LFO") {}
        tabs.addView(envTab, LinearLayout.LayoutParams(0, dp(36f), 1f))
        tabs.addView(lfoTab, LinearLayout.LayoutParams(0, dp(36f), 1f))
        fun showFamily(env: Boolean) {
            envGroup.visibility = if (env) View.VISIBLE else View.GONE
            lfoGroup.visibility = if (env) View.GONE else View.VISIBLE
            styleTab(envTab, env)
            styleTab(lfoTab, !env)
        }
        envTab.setOnClickListener { showFamily(true) }
        lfoTab.setOnClickListener { showFamily(false) }
        panel.addView(tabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36f)))

        // ENV: chips (tap = select, drag = modulate) + ATK HLD DEC SUS REL
        val envPanels = ArrayList<View>()
        val envTitle = title("ENV 1", ModSourceType.ENV.color)
        val envChipRows = chipRows(ModSourceType.ENV, 3) { i -> selectPanel(envPanels, envTitle, "ENV", i) }
        for (r in envChipRows) envGroup.addView(r)
        envGroup.addView(envTitle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(8f), dp(6f), 0, 0) })
        for (e in 1..6) {
            val s = "ENV $e"
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            col.addView(knobRow(
                linearKnob(s, "env_${e}_attack", "ATK", 0f, 2.378414f, 0.1495f, target = false) { envTime(it) },
                linearKnob(s, "env_${e}_hold", "HLD", 0f, 2.378414f, 0f, target = false) { envTime(it) },
                linearKnob(s, "env_${e}_decay", "DEC", 0f, 2.378414f, 1f, target = false) { envTime(it) }
            ))
            col.addView(knobRow(
                linearKnob(s, "env_${e}_sustain", "SUS", 0f, 1f, 1f, target = false) { pct(it) },
                linearKnob(s, "env_${e}_release", "REL", 0f, 2.378414f, 0.5476f, target = false) { envTime(it) },
                View(context)
            ))
            col.visibility = if (e == 1) View.VISIBLE else View.GONE
            envPanels.add(col)
            envGroup.addView(col)
        }
        panel.addView(envGroup)

        // LFO: chips + RATE PHASE AMT SYNC
        val lfoPanels = ArrayList<View>()
        val lfoTitle = title("LFO 1", ModSourceType.LFO.color)
        val lfoChipRows = chipRows(ModSourceType.LFO, 4) { i -> selectPanel(lfoPanels, lfoTitle, "LFO", i) }
        for (r in lfoChipRows) lfoGroup.addView(r)
        lfoGroup.addView(lfoTitle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(8f), dp(6f), 0, 0) })
        for (i in 1..8) {
            val s = "LFO $i"
            val source = "lfo_$i"
            val sync = toggle("lfo_${i}_sync", "SYNC", false, VitalPalette.CYAN)
            // AMT: amount of every route that leaves this LFO (bipolar, default +50 %)
            val amt = VitalKnob(
                context, "lfo_${i}_amount", "AMT", 0.75f,
                formatter = { signedPct(it * 2f - 1f) },
                onValueChanged = { norm ->
                    val amount = norm * 2f - 1f
                    for (key in activeRoutes.keys.filter { it.first == source }) {
                        internalChange = true
                        ModulationRegistry.setAmount(key.first, key.second, amount)
                        internalChange = false
                        bridge.connectMod(key.first, key.second, amount)
                    }
                }
            )
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            col.addView(knobRow(
                linearKnob(s, "lfo_${i}_frequency", "RATE", -7f, 9f, -3f, target = false) { log2Hz(it) },
                linearKnob(s, "lfo_${i}_phase", "PHASE", 0f, 1f, 0f, target = false) { pct(it) },
                amt
            ))
            col.addView(sync, LinearLayout.LayoutParams(dp(96f), dp(40f)).apply { setMargins(dp(8f), dp(4f), 0, 0) })
            col.visibility = if (i == 1) View.VISIBLE else View.GONE
            lfoPanels.add(col)
            lfoGroup.addView(col)
        }
        panel.addView(lfoGroup)

        showFamily(true)
        return scroll(panel)
    }

    /** Chip grid for one family; a tap selects the source, a drag modulates a knob. */
    private fun chipRows(type: ModSourceType, perRow: Int, onSelect: (Int) -> Unit): List<LinearLayout> {
        val rows = ArrayList<LinearLayout>()
        var row: LinearLayout? = null
        for (i in 1..type.count) {
            if ((i - 1) % perRow == 0) {
                row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                rows.add(row)
            }
            val chip = ModSourceChip(context, type, i, onModDropped = dropHandler)
            chip.setOnClickListener { onSelect(i) }
            row!!.addView(chip, LinearLayout.LayoutParams(0, dp(38f), 1f)
                .apply { setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
        }
        return rows
    }

    private fun selectPanel(panels: List<View>, titleView: TextView, prefix: String, index: Int) {
        for ((i, p) in panels.withIndex()) p.visibility = if (i == index - 1) View.VISIBLE else View.GONE
        titleView.text = "$prefix $index"
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  2. EFFECTS
    // ═════════════════════════════════════════════════════════════════════════

    private class Fx(
        val param: String, val label: String,
        val min: Float, val max: Float, val def: Float,
        val integer: Boolean = false, val fmt: (Float) -> String
    )

    private fun effectModule(name: String, onParam: String, accent: Int, knobs: List<Fx>, extra: View? = null): View {
        val box = card()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(toggle(onParam, name, false, accent), LinearLayout.LayoutParams(dp(130f), dp(40f)))
        if (extra != null) header.addView(extra, LinearLayout.LayoutParams(dp(96f), dp(40f)).apply { leftMargin = dp(10f) })
        box.addView(header)
        val views = ArrayList<View>()
        for (k in knobs) views.add(linearKnob(name, k.param, k.label, k.min, k.max, k.def, k.integer, true, k.fmt))
        while (views.size < 6) views.add(View(context))
        box.addView(knobRow(*views.toTypedArray()))
        return box
    }

    private fun buildEffectsPage(): View {
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val violet = VitalPalette.VIOLET
        val cyan = VitalPalette.CYAN
        val orange = VitalPalette.ORANGE

        list.addView(effectModule("CHORUS", "chorus_on", violet, listOf(
            Fx("chorus_dry_wet", "MIX", 0f, 1f, 0.5f) { pct(it) },
            Fx("chorus_feedback", "FEEDBACK", -0.9f, 0.9f, 0.4f) { signedPct(it) },
            Fx("chorus_frequency", "RATE", -6f, 1f, -3f) { log2Hz(it) },
            Fx("chorus_mod_depth", "DEPTH", 0f, 1f, 0.5f) { pct(it) }
        )), cardParams())

        list.addView(effectModule("COMPRESSOR", "compressor_on", cyan, listOf(
            Fx("compressor_mix", "MIX", 0f, 1f, 1f) { pct(it) },
            Fx("compressor_attack", "ATTACK", 0f, 1f, 0.1f) { pct(it) },
            Fx("compressor_release", "RELEASE", 0f, 1f, 0.1f) { pct(it) },
            Fx("compressor_low_gain", "LOW GAIN", -18f, 18f, 0f) { dbText(it) },
            Fx("compressor_band_gain", "BAND GAIN", -18f, 18f, 0f) { dbText(it) },
            Fx("compressor_high_gain", "HIGH GAIN", -18f, 18f, 0f) { dbText(it) }
        )), cardParams())

        list.addView(effectModule("DELAY", "delay_on", orange, listOf(
            Fx("delay_dry_wet", "MIX", 0f, 1f, 0.3f) { pct(it) },
            Fx("delay_feedback", "FEEDBACK", -0.9f, 0.9f, 0.5f) { signedPct(it) },
            Fx("delay_frequency", "TIME", -1f, 5f, 2f) { log2Hz(it) }
        ), toggle("delay_sync", "SYNC", false, orange)), cardParams())

        list.addView(effectModule("DISTORTION", "distortion_on", violet, listOf(
            Fx("distortion_type", "TYPE", 0f, 5f, 0f, true) { intText(it) },
            Fx("distortion_drive", "DRIVE", -12f, 24f, 0f) { dbText(it) },
            Fx("distortion_mix", "MIX", 0f, 1f, 1f) { pct(it) },
            Fx("distortion_filter_cutoff", "CUTOFF", 8f, 136f, 80f) { noteHz(it) },
            Fx("distortion_filter_resonance", "RES", 0f, 1f, 0.5f) { pct(it) }
        )), cardParams())

        list.addView(effectModule("EQ", "eq_on", cyan, listOf(
            Fx("eq_low_gain", "LOW", -12f, 12f, 0f) { dbText(it) },
            Fx("eq_band_gain", "BAND", -12f, 12f, 0f) { dbText(it) },
            Fx("eq_high_gain", "HIGH", -12f, 12f, 0f) { dbText(it) }
        )), cardParams())

        list.addView(effectModule("FILTER", "filter_fx_on", orange, listOf(
            Fx("filter_fx_cutoff", "CUTOFF", 8f, 136f, 60f) { noteHz(it) },
            Fx("filter_fx_resonance", "RES", 0f, 1f, 0.5f) { pct(it) },
            Fx("filter_fx_blend", "BLEND", 0f, 2f, 0f) { plain(it) },
            Fx("filter_fx_drive", "DRIVE", 0f, 20f, 0f) { dbText(it) },
            Fx("filter_fx_mix", "MIX", 0f, 1f, 1f) { pct(it) }
        )), cardParams())

        list.addView(effectModule("FLANGER", "flanger_on", violet, listOf(
            Fx("flanger_dry_wet", "MIX", 0f, 1f, 0.5f) { pct(it) },
            Fx("flanger_feedback", "FEEDBACK", -0.9f, 0.9f, 0.5f) { signedPct(it) },
            Fx("flanger_frequency", "RATE", -4f, 1f, -3f) { log2Hz(it) },
            Fx("flanger_center", "CENTER", 40f, 100f, 64f) { noteHz(it) },
            Fx("flanger_mod_depth", "DEPTH", 0f, 1f, 0.5f) { pct(it) }
        )), cardParams())

        list.addView(effectModule("PHASER", "phaser_on", cyan, listOf(
            Fx("phaser_dry_wet", "MIX", 0f, 1f, 0.5f) { pct(it) },
            Fx("phaser_feedback", "FEEDBACK", -0.9f, 0.9f, 0.5f) { signedPct(it) },
            Fx("phaser_frequency", "RATE", -4f, 1f, -3f) { log2Hz(it) },
            Fx("phaser_center", "CENTER", 40f, 100f, 80f) { noteHz(it) },
            Fx("phaser_mod_depth", "DEPTH", 0f, 1f, 0.5f) { pct(it) }
        )), cardParams())

        list.addView(effectModule("REVERB", "reverb_on", orange, listOf(
            Fx("reverb_dry_wet", "MIX", 0f, 1f, 0.25f) { pct(it) },
            Fx("reverb_size", "SIZE", 0f, 1f, 0.5f) { pct(it) },
            Fx("reverb_decay_time", "DECAY", -4f, 4f, 0f) { plain(it) },
            Fx("reverb_chorus_amount", "CHORUS", 0f, 1f, 0f) { pct(it) }
        )), cardParams())

        return scroll(list)
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  4. ADVANCED
    // ═════════════════════════════════════════════════════════════════════════

    private fun buildAdvancedPage(): View {
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val box = card()
        box.addView(title("ENGINE"))

        val polyKnob = VitalKnob(
            context, "polyphony", "POLYPHONY", (8f - 1f) / 31f,
            formatter = { "${1 + (it * 31f).roundToInt()}" },
            onValueChanged = { n ->
                poly = 1 + (n * 31f).roundToInt()
                if (!mono) applyPolyphony()
            }
        )
        val bendKnob = linearKnob("ENGINE", "pitch_bend_range", "PITCH BEND", 0f, 48f, 2f,
            integer = true, target = false) { "${it.roundToInt()} st" }

        val overs = StepSelector(context, listOf("1x", "2x", "4x", "8x"), 1) {
            bridge.setParam("oversampling", it.toFloat())
        }
        pushers.add { bridge.setParam("oversampling", overs.index.toFloat()) }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(polyKnob, LinearLayout.LayoutParams(dp(120f), dp(128f)))
        row.addView(bendKnob, LinearLayout.LayoutParams(dp(120f), dp(128f)).apply { leftMargin = dp(8f) })

        val overBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        overBox.addView(hint("OVERSAMPLING"))
        overBox.addView(overs, LinearLayout.LayoutParams(dp(180f), dp(36f)).apply { topMargin = dp(4f) })
        row.addView(overBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(24f) })

        row.addView(actionButton("PANIC (ALL NOTES OFF)", VitalPalette.ORANGE) { bridge.allNotesOff() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48f)).apply { leftMargin = dp(32f) })

        box.addView(row)
        list.addView(box, cardParams())
        return scroll(list)
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  3. MATRIX
    // ═════════════════════════════════════════════════════════════════════════

    private fun sourceName(id: String): String {
        val type = ModSourceType.fromSourceId(id) ?: return id
        return "${type.shortName} ${id.substringAfterLast('_')}"
    }

    private fun buildMatrixPage(): View {
        val page = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // manual route creation: [source <>] -> [target <>] [ADD]
        val sourceIds = ModSourceType.values().flatMap { t -> (1..t.count).map { t.sourceId(it) } }
        val targetIds = modTargets.keys.filter { isModulatable(it) }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setBackgroundColor(VitalPalette.CARD)
        }
        val sourceSel = StepSelector(context, sourceIds.map { sourceName(it) }, 0) {}
        val targetSel = StepSelector(context, targetIds.map { modTargets[it] ?: it }, 0) {}
        bar.addView(sourceSel, LinearLayout.LayoutParams(dp(170f), dp(38f)))
        bar.addView(title("->").apply { setPadding(dp(10f), 0, dp(10f), 0) })
        bar.addView(targetSel, LinearLayout.LayoutParams(0, dp(38f), 1f))
        bar.addView(actionButton("ADD ROUTE", VitalPalette.VIOLET) {
            if (targetIds.isNotEmpty()) {
                val src = sourceIds[sourceSel.index]
                val dst = targetIds[targetSel.index]
                val amount = ModulationRegistry.DEFAULT_MOD_AMOUNT
                ModulationRegistry.addModulation(src, dst, amount)
                bridge.connectMod(src, dst, amount)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)).apply { leftMargin = dp(12f) })
        page.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        matrixList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        page.addView(scroll(matrixList), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun refreshMatrix() {
        if (!::matrixList.isInitialized) return
        matrixList.removeAllViews()
        if (activeRoutes.isEmpty()) {
            matrixList.addView(hint("No active routes. Drag an ENV / LFO / MACRO / RND chip onto a knob in VOICE, or use ADD ROUTE.")
                .apply { setPadding(dp(16f), dp(16f), dp(16f), dp(16f)) })
            return
        }
        for ((key, amount) in activeRoutes.entries.toList().map { it.key to it.value }) {
            matrixList.addView(routeRow(key.first, key.second, amount), cardParams())
        }
    }

    private fun routeRow(source: String, dest: String, amount: Float): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(VitalPalette.CARD)
            setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
        }
        val color = ModSourceType.fromSourceId(source)?.color ?: VitalPalette.CYAN
        val label = TextView(context).apply {
            text = "${sourceName(source)}  ->  ${modTargets[dest] ?: dest}"
            setTextColor(color)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val knob = VitalKnob(
            context, "mod_amount:$source>$dest", "AMOUNT", 0.75f,
            formatter = { signedPct(it * 2f - 1f) },
            onValueChanged = { norm ->
                val a = norm * 2f - 1f
                internalChange = true                   // do not rebuild the list while the knob is dragged
                ModulationRegistry.setAmount(source, dest, a)
                internalChange = false
                bridge.connectMod(source, dest, a)
            }
        )
        knob.setNorm((amount + 1f) / 2f, false)
        row.addView(knob, LinearLayout.LayoutParams(dp(110f), dp(128f)))

        // Remove: the route disappears from the registry and its amount is set to 0 in the engine.
        row.addView(actionButton("DELETE", VitalPalette.ORANGE) {
            ModulationRegistry.removeModulation(source, dest)
            bridge.connectMod(source, dest, 0f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)).apply { leftMargin = dp(12f) })
        return row
    }
}
