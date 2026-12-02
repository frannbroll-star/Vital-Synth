package com.servital.synth

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ═════════════════════════════════════════════════════════════════════════════
//  1. Palette (Vital dark style)
// ═════════════════════════════════════════════════════════════════════════════

object VitalPalette {
    @JvmField val BACKGROUND: Int = Color.parseColor("#181A20")
    @JvmField val CARD: Int = Color.parseColor("#23262F")
    @JvmField val VIOLET: Int = Color.parseColor("#A855F7")
    @JvmField val CYAN: Int = Color.parseColor("#38BDF8")
    @JvmField val ORANGE: Int = Color.parseColor("#F97316")

    // Neutrals / helpers derived for the controls
    @JvmField val CYAN_LIGHT: Int = Color.parseColor("#7DD3FC")
    @JvmField val TRACK: Int = Color.parseColor("#3A3F4C")
    @JvmField val TEXT: Int = Color.parseColor("#E5E7EB")
    @JvmField val TEXT_DIM: Int = Color.parseColor("#9CA3AF")
    @JvmField val KEY_WHITE: Int = Color.parseColor("#E5E7EB")
    @JvmField val KEY_BLACK: Int = Color.parseColor("#0F1116")
}

private fun Int.withAlpha(alpha: Int): Int =
    Color.argb(alpha.coerceIn(0, 255), Color.red(this), Color.green(this), Color.blue(this))

private fun View.density(): Float = resources.displayMetrics.density

// ═════════════════════════════════════════════════════════════════════════════
//  Modulation model + global registry
// ═════════════════════════════════════════════════════════════════════════════

/** Modulation source families. Ids follow Vital's names: env_1, lfo_1, macro_control_1, random_1. */
enum class ModSourceType(
    val idPrefix: String,
    val shortName: String,
    val count: Int,
    val color: Int
) {
    ENV("env", "ENV", 6, VitalPalette.ORANGE),
    LFO("lfo", "LFO", 8, VitalPalette.CYAN),
    MACRO("macro_control", "MACRO", 4, VitalPalette.VIOLET),
    RANDOM("random", "RND", 4, VitalPalette.CYAN_LIGHT);

    fun sourceId(index: Int): String = "${idPrefix}_$index"

    companion object {
        fun fromSourceId(sourceId: String): ModSourceType? =
            values().firstOrNull { sourceId.startsWith(it.idPrefix + "_") }
    }
}

/** One modulation routing. [amount] is bipolar, -1…+1, as a fraction of the knob's range. */
data class ModConnection(
    val sourceId: String,
    val paramId: String,
    val amount: Float
) {
    val color: Int
        get() = ModSourceType.fromSourceId(sourceId)?.color ?: VitalPalette.CYAN
}

/**
 * Global registry of every [VitalKnob] (by `paramId`) and of the modulations routed to them.
 * Main-thread only: it is touched from touch handlers and from `onDraw`.
 */
object ModulationRegistry {

    const val DEFAULT_MOD_AMOUNT = 0.5f

    interface Listener {
        fun onModulationChanged(connection: ModConnection, removed: Boolean)
    }

    private val knobs = LinkedHashMap<String, WeakReference<VitalKnob>>()
    private val connections = ArrayList<ModConnection>()
    private val listeners = ArrayList<Listener>()

    private val tmpRect = Rect()
    private val tmpLoc = IntArray(2)

    // ── Knobs ────────────────────────────────────────────────────────────────

    fun register(knob: VitalKnob) {
        knobs[knob.paramId] = WeakReference(knob)
        knob.onModulationsChanged()
    }

    fun unregister(knob: VitalKnob) {
        val current = knobs[knob.paramId]?.get()
        if (current == null || current === knob) knobs.remove(knob.paramId)
    }

    fun knobFor(paramId: String): VitalKnob? = knobs[paramId]?.get()

    /** Visible knob under the given screen coordinates (e.g. `MotionEvent.rawX/rawY`), or null. */
    fun findKnobAt(rawX: Float, rawY: Float): VitalKnob? {
        val x = rawX.roundToInt()
        val y = rawY.roundToInt()
        val dead = ArrayList<String>()
        var hit: VitalKnob? = null
        for ((id, ref) in knobs) {
            val knob = ref.get()
            if (knob == null) { dead.add(id); continue }
            if (hit != null || !knob.isShown) continue
            if (!knob.getLocalVisibleRect(tmpRect)) continue      // honours ScrollView clipping
            knob.getLocationOnScreen(tmpLoc)
            tmpRect.offset(tmpLoc[0], tmpLoc[1])
            if (tmpRect.contains(x, y)) hit = knob
        }
        for (id in dead) knobs.remove(id)
        return hit
    }

    // ── Modulations ──────────────────────────────────────────────────────────

    fun addListener(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    /** Creates the routing, or overwrites its amount if it already exists. */
    fun addModulation(sourceId: String, paramId: String, amount: Float = DEFAULT_MOD_AMOUNT): ModConnection {
        val conn = ModConnection(sourceId, paramId, amount.coerceIn(-1f, 1f))
        val i = connections.indexOfFirst { it.sourceId == sourceId && it.paramId == paramId }
        if (i >= 0) connections[i] = conn else connections.add(conn)
        notifyChanged(conn, removed = false)
        return conn
    }

    fun setAmount(sourceId: String, paramId: String, amount: Float) {
        if (connections.any { it.sourceId == sourceId && it.paramId == paramId })
            addModulation(sourceId, paramId, amount)
    }

    fun removeModulation(sourceId: String, paramId: String) {
        val i = connections.indexOfFirst { it.sourceId == sourceId && it.paramId == paramId }
        if (i < 0) return
        val conn = connections.removeAt(i)
        notifyChanged(conn, removed = true)
    }

    fun clearAll() {
        val old = ArrayList(connections)
        connections.clear()
        for (c in old) notifyChanged(c, removed = true)
    }

    fun modulationsFor(paramId: String): List<ModConnection> =
        connections.filter { it.paramId == paramId }

    private fun notifyChanged(conn: ModConnection, removed: Boolean) {
        knobFor(conn.paramId)?.onModulationsChanged()
        for (l in ArrayList(listeners)) l.onModulationChanged(conn, removed)
    }
}

// ═════════════════════════════════════════════════════════════════════════════
//  2. VitalKnob
// ═════════════════════════════════════════════════════════════════════════════

/**
 * Rotary knob with neon arc, label and formatted value.
 *
 * Gesture: touch and hold, then drag up/down anywhere on screen (the view keeps the gesture even
 * when the finger leaves its bounds). `requestDisallowInterceptTouchEvent(true)` on ACTION_DOWN
 * stops a parent ScrollView from stealing the touch. Double tap resets to [defaultNorm].
 *
 * Registers itself in [ModulationRegistry] under [paramId] so it can receive modulations.
 */
@SuppressLint("ClickableViewAccessibility")
class VitalKnob constructor(
    context: Context,
    val paramId: String,
    var label: String = paramId,
    val defaultNorm: Float = 0f,
    var formatter: (Float) -> String = { "${(it * 100f).roundToInt()}%" },
    var onValueChanged: ((norm: Float) -> Unit)? = null
) : View(context) {

    companion object {
        private const val MAX_MOD_RINGS = 3
        private const val START_ANGLE = 135f
        private const val SWEEP = 270f
    }

    /** Normalised value 0…1. */
    var norm: Float = defaultNorm.coerceIn(0f, 1f)
        private set

    private val d = density()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val dragRangePx = 220f * d                 // full travel of the knob

    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var lastTapTime = 0L
    private var dropHighlight = false

    private val oval = RectF()
    private val box = RectF()

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.CARD }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = VitalPalette.CYAN
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f * d; color = VitalPalette.TRACK
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = 11f * d; color = VitalPalette.VIOLET.withAlpha(60)
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f * d; color = VitalPalette.VIOLET
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val modTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 3f * d
    }
    private val modArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 3f * d
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; color = VitalPalette.TEXT_DIM
        typeface = Typeface.DEFAULT_BOLD
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; color = VitalPalette.TEXT
        textSize = 13f * d; typeface = Typeface.DEFAULT_BOLD
    }

    init {
        isClickable = true
        ModulationRegistry.register(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ModulationRegistry.register(this)
    }

    override fun onDetachedFromWindow() {
        ModulationRegistry.unregister(this)
        super.onDetachedFromWindow()
    }

    // ── API ──────────────────────────────────────────────────────────────────

    fun setNorm(value: Float, notify: Boolean = true) {
        val v = value.coerceIn(0f, 1f)
        if (v == norm) return
        norm = v
        invalidate()
        if (notify) onValueChanged?.invoke(norm)
    }

    /** Called by [ModulationRegistry] when this knob's routings change. */
    fun onModulationsChanged() = invalidate()

    /** Called by a [ModSourceChip] while a modulation is dragged over this knob. */
    fun setDropHighlight(on: Boolean) {
        if (dropHighlight == on) return
        dropHighlight = on
        invalidate()
    }

    // ── Layout / drawing ─────────────────────────────────────────────────────

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((104f * d).roundToInt(), widthMeasureSpec),
            resolveSize((132f * d).roundToInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        box.set(0f, 0f, w, h)
        canvas.drawRoundRect(box, 14f * d, 14f * d, cardPaint)
        if (dropHighlight) {
            box.inset(1f * d, 1f * d)
            canvas.drawRoundRect(box, 14f * d, 14f * d, highlightPaint)
        }

        // label (shrunk to fit the card)
        labelPaint.textSize = 11f * d
        val maxLabelW = w - 10f * d
        while (labelPaint.measureText(label) > maxLabelW && labelPaint.textSize > 7f * d)
            labelPaint.textSize = labelPaint.textSize - 0.5f * d
        canvas.drawText(label, w / 2f, 15f * d, labelPaint)

        val topH = 22f * d
        val bottomH = 22f * d
        val availH = h - topH - bottomH
        val cx = w / 2f
        val cy = topH + availH / 2f
        val ringSpace = 8f * d + (MAX_MOD_RINGS - 1) * 5f * d + 3f * d
        val r = (min(w - 12f * d, availH) / 2f - ringSpace).coerceAtLeast(8f * d)

        // value arc (neon)
        oval.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint)
        if (norm > 0f) {
            canvas.drawArc(oval, START_ANGLE, SWEEP * norm, false, glowPaint)
            canvas.drawArc(oval, START_ANGLE, SWEEP * norm, false, arcPaint)
        }
        val ang = Math.toRadians((START_ANGLE + SWEEP * norm).toDouble())
        canvas.drawCircle(
            (cx + cos(ang) * r).toFloat(), (cy + sin(ang) * r).toFloat(), 3f * d, dotPaint
        )

        // modulation rings (outside the value arc, one per routing)
        val mods = ModulationRegistry.modulationsFor(paramId)
        for ((i, m) in mods.take(MAX_MOD_RINGS).withIndex()) {
            val rr = r + 8f * d + i * 5f * d
            oval.set(cx - rr, cy - rr, cx + rr, cy + rr)
            modTrackPaint.color = m.color.withAlpha(50)
            canvas.drawArc(oval, START_ANGLE, SWEEP, false, modTrackPaint)
            val from = norm
            val to = (norm + m.amount).coerceIn(0f, 1f)
            modArcPaint.color = m.color
            canvas.drawArc(
                oval, START_ANGLE + SWEEP * from, SWEEP * (to - from), false, modArcPaint
            )
        }

        canvas.drawText(formatter(norm), cx, h - 7f * d, valuePaint)
    }

    // ── Touch: Drag-and-Hold + double tap ────────────────────────────────────

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // No ScrollView may steal the touch while the knob is held.
                parent?.requestDisallowInterceptTouchEvent(true)
                lastY = e.y
                downX = e.x
                downY = e.y
                downTime = e.eventTime
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                // MOVE events keep arriving even when the finger leaves the view's bounds.
                parent?.requestDisallowInterceptTouchEvent(true)
                if (!moved) {
                    if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) {
                        moved = true
                        lastY = e.y
                    }
                } else {
                    val dy = lastY - e.y                       // drag up = increase
                    lastY = e.y
                    setNorm(norm + dy / dragRangePx, true)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!moved && e.eventTime - downTime < 250L) {
                    if (e.eventTime - lastTapTime < 350L) {
                        lastTapTime = 0L
                        setNorm(defaultNorm, true)             // double tap → default
                    } else {
                        lastTapTime = e.eventTime
                    }
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}

// ═════════════════════════════════════════════════════════════════════════════
//  3. ModSourceChip (drag-and-drop modulation)
// ═════════════════════════════════════════════════════════════════════════════

/** Translucent circle that follows the finger while a modulation is being dragged. */
private class DragGhostView(
    context: Context,
    private val text: String,
    private val color: Int
) : View(context) {

    private val d = density()
    private var rx = 0f
    private var ry = 0f
    private val loc = IntArray(2)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 10f * d
        typeface = Typeface.DEFAULT_BOLD; this.color = Color.WHITE
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun moveTo(rawX: Float, rawY: Float) {
        rx = rawX
        ry = rawY
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(loc)
        val x = rx - loc[0]
        val y = ry - loc[1]
        fill.color = color.withAlpha(140)
        ring.color = color
        canvas.drawCircle(x, y, 26f * d, fill)
        canvas.drawCircle(x, y, 26f * d, ring)
        canvas.drawText(text, x, y + 4f * d, label)
    }
}

/**
 * Touch chip for one modulation source (ENV 1..6, LFO 1..8, MACRO 1..4, RND 1..4).
 *
 * Touch and hold, drag, and release over any [VitalKnob]: the chip routes the source into that
 * knob via [ModulationRegistry] (which draws the modulation ring) and calls
 * `onModDropped(sourceId, targetParamId, defaultAmount)`. A plain tap calls `performClick()`.
 */
@SuppressLint("ClickableViewAccessibility")
class ModSourceChip(
    context: Context,
    val sourceType: ModSourceType,
    val index: Int,
    val defaultAmount: Float = ModulationRegistry.DEFAULT_MOD_AMOUNT,
    var onModDropped: ((sourceId: String, targetParamId: String, defaultAmount: Float) -> Unit)? = null
) : View(context) {

    companion object {
        /** Every chip of the four families, in order: ENV 1..6, LFO 1..8, MACRO 1..4, RND 1..4. */
        fun createAll(
            context: Context,
            onModDropped: ((sourceId: String, targetParamId: String, defaultAmount: Float) -> Unit)? = null
        ): List<ModSourceChip> =
            ModSourceType.values().flatMap { type ->
                (1..type.count).map { ModSourceChip(context, type, it, onModDropped = onModDropped) }
            }
    }

    val sourceId: String = sourceType.sourceId(index)
    val displayName: String = "${sourceType.shortName} $index"

    private val d = density()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var overlay: DragGhostView? = null
    private var hovered: VitalKnob? = null

    private val box = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 11f * d; typeface = Typeface.DEFAULT_BOLD
    }

    init {
        isClickable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((44f * d).roundToInt(), widthMeasureSpec),
            resolveSize((36f * d).roundToInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val c = sourceType.color
        val active = isPressed || dragging
        box.set(1f * d, 1f * d, width - 1f * d, height - 1f * d)
        bgPaint.color = if (active) c.withAlpha(110) else VitalPalette.CARD
        strokePaint.color = c
        canvas.drawRoundRect(box, 10f * d, 10f * d, bgPaint)
        canvas.drawRoundRect(box, 10f * d, 10f * d, strokePaint)
        textPaint.color = if (active) Color.WHITE else c
        val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(displayName, width / 2f, y, textPaint)
    }

    // ── Drag-and-drop ────────────────────────────────────────────────────────

    private fun beginDrag(rawX: Float, rawY: Float) {
        dragging = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val ghost = DragGhostView(context, displayName, sourceType.color)
        (rootView as? ViewGroup)?.addView(
            ghost, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        overlay = ghost
        ghost.moveTo(rawX, rawY)
        invalidate()
    }

    private fun updateDrag(rawX: Float, rawY: Float) {
        overlay?.moveTo(rawX, rawY)
        val target = ModulationRegistry.findKnobAt(rawX, rawY)
        if (target !== hovered) {
            hovered?.setDropHighlight(false)
            target?.setDropHighlight(true)
            hovered = target
        }
    }

    private fun endDrag(drop: Boolean, rawX: Float, rawY: Float) {
        val target = if (drop) ModulationRegistry.findKnobAt(rawX, rawY) else null
        hovered?.setDropHighlight(false)
        hovered = null
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        dragging = false
        invalidate()

        if (target != null) {
            ModulationRegistry.addModulation(sourceId, target.paramId, defaultAmount)
            onModDropped?.invoke(sourceId, target.paramId, defaultAmount)
        }
    }

    override fun onDetachedFromWindow() {
        if (dragging) endDrag(false, 0f, 0f)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downRawX = e.rawX
                downRawY = e.rawY
                dragging = false
                isPressed = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (!dragging && hypot(e.rawX - downRawX, e.rawY - downRawY) > slop)
                    beginDrag(e.rawX, e.rawY)
                if (dragging) updateDrag(e.rawX, e.rawY)
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isPressed = false
                if (dragging) endDrag(true, e.rawX, e.rawY)
                else { invalidate(); performClick() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isPressed = false
                if (dragging) endDrag(false, e.rawX, e.rawY) else invalidate()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * Ready-made panel with all sources: row 1 ENV 1..6, row 2 LFO 1..8, row 3 MACRO 1..4 + RND 1..4.
 * Chips share the row width, so it fits a portrait phone without scrolling.
 */
class ModSourceBank(
    context: Context,
    onModDropped: ((sourceId: String, targetParamId: String, defaultAmount: Float) -> Unit)? = null
) : LinearLayout(context) {

    val chips: List<ModSourceChip> = ModSourceChip.createAll(context, onModDropped)

    init {
        orientation = VERTICAL
        val d = density()
        val rows = listOf(
            chips.filter { it.sourceType == ModSourceType.ENV },
            chips.filter { it.sourceType == ModSourceType.LFO },
            chips.filter { it.sourceType == ModSourceType.MACRO || it.sourceType == ModSourceType.RANDOM }
        )
        for (rowChips in rows) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (chip in rowChips) {
                val lp = LayoutParams(0, (36f * d).roundToInt(), 1f)
                lp.setMargins((2f * d).roundToInt(), (2f * d).roundToInt(), (2f * d).roundToInt(), (2f * d).roundToInt())
                row.addView(chip, lp)
            }
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
//  4a. VitalToggleButton
// ═════════════════════════════════════════════════════════════════════════════

/** On/off button with an LED. Tap toggles. */
@SuppressLint("ClickableViewAccessibility")
class VitalToggleButton @JvmOverloads constructor(
    context: Context,
    var label: String,
    checked: Boolean = false,
    var accent: Int = VitalPalette.VIOLET,
    var onCheckedChange: ((Boolean) -> Unit)? = null
) : View(context) {

    var isOn: Boolean = checked
        private set

    private val d = density()
    private val box = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d
    }
    private val ledPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 12f * d; typeface = Typeface.DEFAULT_BOLD
    }
    private val tmp = Rect()

    init {
        isClickable = true
    }

    fun setOn(value: Boolean, notify: Boolean = true) {
        if (value == isOn) return
        isOn = value
        invalidate()
        if (notify) onCheckedChange?.invoke(isOn)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((76f * d).roundToInt(), widthMeasureSpec),
            resolveSize((40f * d).roundToInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        box.set(1f * d, 1f * d, width - 1f * d, height - 1f * d)
        bgPaint.color = when {
            isOn && isPressed -> accent.withAlpha(120)
            isOn -> accent.withAlpha(80)
            isPressed -> VitalPalette.TRACK
            else -> VitalPalette.CARD
        }
        strokePaint.color = if (isOn) accent else VitalPalette.TRACK
        canvas.drawRoundRect(box, 12f * d, 12f * d, bgPaint)
        canvas.drawRoundRect(box, 12f * d, 12f * d, strokePaint)

        // LED
        val ledX = 14f * d
        val ledY = height / 2f
        if (isOn) {
            ledPaint.color = accent.withAlpha(70)
            canvas.drawCircle(ledX, ledY, 7f * d, ledPaint)
        }
        ledPaint.color = if (isOn) accent else VitalPalette.TRACK
        canvas.drawCircle(ledX, ledY, 4f * d, ledPaint)

        textPaint.color = if (isOn) VitalPalette.TEXT else VitalPalette.TEXT_DIM
        textPaint.getTextBounds(label, 0, label.length, tmp)
        val textX = ledX + 8f * d + (width - ledX - 8f * d) / 2f
        canvas.drawText(label, textX, height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressed = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val inside = e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()
                if (isPressed != inside) { isPressed = inside; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val inside = isPressed
                isPressed = false
                if (inside) {
                    setOn(!isOn, true)
                    performClick()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}

// ═════════════════════════════════════════════════════════════════════════════
//  4b. VitalPianoKeyboard (2 octaves, multitouch, glissando, octave selector C0…C6)
// ═════════════════════════════════════════════════════════════════════════════

/** Octave selector: seven segments C0…C6 (the selected C is the lowest key of the keyboard). */
@SuppressLint("ClickableViewAccessibility")
private class OctaveSelectorView(
    context: Context,
    var selected: Int,
    private val onSelect: (Int) -> Unit
) : View(context) {

    companion object { const val COUNT = 7 }

    private val d = density()
    private val box = RectF()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = VitalPalette.VIOLET
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 12f * d; typeface = Typeface.DEFAULT_BOLD
    }

    override fun onDraw(canvas: Canvas) {
        val segW = width / COUNT.toFloat()
        for (i in 0 until COUNT) {
            box.set(i * segW + 2f * d, 2f * d, (i + 1) * segW - 2f * d, height - 2f * d)
            bg.color = if (i == selected) VitalPalette.VIOLET.withAlpha(150) else VitalPalette.CARD
            canvas.drawRoundRect(box, 8f * d, 8f * d, bg)
            if (i == selected) canvas.drawRoundRect(box, 8f * d, 8f * d, stroke)
            text.color = if (i == selected) Color.WHITE else VitalPalette.TEXT_DIM
            canvas.drawText(
                "C$i", box.centerX(), box.centerY() - (text.descent() + text.ascent()) / 2f, text
            )
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = (e.x / (width / COUNT.toFloat())).toInt().coerceIn(0, COUNT - 1)
                if (i != selected) onSelect(i)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}

/** Keys of the 2-octave keyboard (25 semitones: C … C+2 octaves). Multitouch with glissando. */
@SuppressLint("ClickableViewAccessibility")
private class PianoKeysView(
    context: Context,
    private val baseNote: () -> Int,
    private val baseOctave: () -> Int,
    private val noteOn: (note: Int, velocity: Float) -> Unit,
    private val noteOff: (note: Int) -> Unit
) : View(context) {

    private class Key(val semitone: Int, val black: Boolean, val whitesBefore: Int)

    companion object {
        const val NUM_SEMITONES = 25
        private val BLACK_STEPS = setOf(1, 3, 6, 8, 10)

        private val KEYS: List<Key> = run {
            var whites = 0
            (0 until NUM_SEMITONES).map { s ->
                if ((s % 12) in BLACK_STEPS) Key(s, true, whites)
                else Key(s, false, whites).also { whites++ }
            }
        }
        private val WHITE_KEYS: List<Key> = KEYS.filter { !it.black }
        private val BLACK_KEYS: List<Key> = KEYS.filter { it.black }
    }

    private val d = density()
    private val pointerKey = HashMap<Int, Int>()         // pointerId → semitone
    private val fingers = IntArray(NUM_SEMITONES)        // fingers per semitone

    private val rect = RectF()
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.KEY_WHITE }
    private val whiteDown = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.VIOLET }
    private val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.KEY_BLACK }
    private val blackDown = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VitalPalette.CYAN }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = VitalPalette.TRACK
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 10f * d
        typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#6B7280")
    }

    private fun whiteW() = width / WHITE_KEYS.size.toFloat()
    private fun blackW() = whiteW() * 0.62f
    private fun blackH() = height * 0.62f

    private fun semitoneAt(x: Float, y: Float): Int {
        val ww = whiteW()
        val bw = blackW()
        val cx = x.coerceIn(0f, width - 1f)
        val cy = y.coerceIn(0f, height - 1f)
        if (cy < blackH()) {
            for (k in BLACK_KEYS) {
                val center = k.whitesBefore * ww
                if (cx >= center - bw / 2f && cx <= center + bw / 2f) return k.semitone
            }
        }
        val idx = (cx / ww).toInt().coerceIn(0, WHITE_KEYS.size - 1)
        return WHITE_KEYS[idx].semitone
    }

    private fun velocityAt(y: Float): Float =
        (0.35f + 0.65f * (y / height.toFloat())).coerceIn(0.1f, 1f)

    private fun press(pointerId: Int, semitone: Int, y: Float) {
        pointerKey[pointerId] = semitone
        if (fingers[semitone]++ == 0) noteOn(baseNote() + semitone, velocityAt(y))
    }

    private fun release(pointerId: Int) {
        val semitone = pointerKey.remove(pointerId) ?: return
        if (fingers[semitone] > 0 && --fingers[semitone] == 0) noteOff(baseNote() + semitone)
    }

    fun releaseAll() {
        for (id in pointerKey.keys.toList()) release(id)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val ww = whiteW()
        val bw = blackW()
        for ((i, k) in WHITE_KEYS.withIndex()) {
            rect.set(i * ww, 0f, (i + 1) * ww, height.toFloat())
            canvas.drawRect(rect, if (fingers[k.semitone] > 0) whiteDown else whitePaint)
            canvas.drawRect(rect, linePaint)
            if (k.semitone % 12 == 0)
                canvas.drawText("C${baseOctave() + k.semitone / 12}", rect.centerX(), height - 8f * d, labelPaint)
        }
        for (k in BLACK_KEYS) {
            val center = k.whitesBefore * ww
            rect.set(center - bw / 2f, 0f, center + bw / 2f, blackH())
            canvas.drawRoundRect(rect, 3f * d, 3f * d, if (fingers[k.semitone] > 0) blackDown else blackPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = e.actionIndex
                press(e.getPointerId(i), semitoneAt(e.getX(i), e.getY(i)), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                // Glissando: sliding onto another key releases the old note and plays the new one.
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    val s = semitoneAt(e.getX(i), e.getY(i))
                    if (pointerKey[id] != s) {
                        release(id)
                        press(id, s, e.getY(i))
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                release(e.getPointerId(e.actionIndex))
                if (e.actionMasked == MotionEvent.ACTION_UP)
                    parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                releaseAll()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            else -> return super.onTouchEvent(e)
        }
        invalidate()
        return true
    }
}

/**
 * Two-octave multitouch keyboard (25 keys) with glissando and an octave selector C0…C6.
 * The selected C is the lowest key; MIDI note = 12 + 12 * octave + semitone (C0 = 12, C2 = 36).
 * Changing octave first releases every held note.
 */
class VitalPianoKeyboard @JvmOverloads constructor(
    context: Context,
    initialOctave: Int = 2,
    var onNoteOn: ((note: Int, velocity: Float) -> Unit)? = null,
    var onNoteOff: ((note: Int) -> Unit)? = null,
    var onOctaveChanged: ((octave: Int) -> Unit)? = null
) : LinearLayout(context) {

    companion object {
        const val MIN_OCTAVE = 0
        const val MAX_OCTAVE = 6
    }

    /** Selected octave 0…6 (C0…C6). */
    var octave: Int = initialOctave.coerceIn(MIN_OCTAVE, MAX_OCTAVE)
        set(value) {
            val v = value.coerceIn(MIN_OCTAVE, MAX_OCTAVE)
            if (v == field) return
            keys.releaseAll()                    // noteOff with the old base before moving
            field = v
            selector.selected = v
            selector.invalidate()
            keys.invalidate()
            onOctaveChanged?.invoke(v)
        }

    val baseNote: Int get() = 12 + 12 * octave

    private val selector: OctaveSelectorView
    private val keys: PianoKeysView

    init {
        orientation = VERTICAL
        setBackgroundColor(VitalPalette.BACKGROUND)
        val d = density()

        selector = OctaveSelectorView(context, octave) { octave = it }
        keys = PianoKeysView(
            context,
            baseNote = { baseNote },
            baseOctave = { octave },
            noteOn = { n, v -> onNoteOn?.invoke(n, v) },
            noteOff = { n -> onNoteOff?.invoke(n) }
        )

        addView(selector, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (36f * d).roundToInt()))
        addView(keys, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        gravity = Gravity.FILL
    }

    fun releaseAll() = keys.releaseAll()
}
