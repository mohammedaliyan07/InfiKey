package com.infikey.view

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.AnimationUtils
import com.infikey.prefs.Prefs
import kotlin.math.abs

/**
 * The InfiKey keyboard surface: neumorphic rounded keys drawn on a Canvas,
 * long-press popups, glide tracking, swipe gestures, background image with
 * dim/blur and one-handed mode. No XML involved.
 */
class KeyboardView(context: Context) : View(context) {

    companion object { const val TAG = "KeyboardView" }

    /** Layouts whose glyphs need the system Noto Indic faces (#40). */
    private val INDIC_IDS = setOf(
        "devanagari", "bengali", "tamil", "telugu", "kannada", "malayalam",
        "gujarati", "gurmukhi", "odia", "urdu", "ol_chiki"
    )

    interface Callbacks {
        fun onKey(output: String, action: com.infikey.layout.KeyAction)
        fun onGlideStart(x: Float, y: Float)
        fun onGlideMove(x: Float, y: Float)
        fun onGlideEnd(cancelled: Boolean)
        fun onHideRequest()
        /** Shape gesture detected: "caret" or "circle" (#74). */
        fun onShape(shape: String)
    }

    var callbacks: Callbacks? = null

    private val prefs = Prefs(context)
    // read the SHARED theme engine: this view's own ThemeEngine cached the
    // theme forever — picking a new theme in settings never reached the
    // keyboard until the process was killed
    private val theme get() = com.infikey.Global.themes.current()

    // layout geometry
    private var layout: com.infikey.layout.Layout? = null
    private val keyRects = mutableListOf<Pair<RectF, com.infikey.layout.Key>>()
    private var keyH = 0f
    private var gap = 0f
    private var shiftOn = false
    private var capsLocked = false
    /** One-handed dock: -1 = left edge, 0 = off, +1 = right edge. */
    private var oneHandedDock = 0f

    // paints
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keySpecialFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgClipPath = Path()
    private val fullRect = RectF()

    // cached BlurMaskFilters: the neumorphic shadow, press glow and idle glow
    // each built a fresh filter per key per frame (~30 keys × 60 fps ≈ 1 800
    // native allocations/s) — enough GC churn to stutter typing even after the
    // software layer was removed. Density never changes for a live view, so
    // the radii repeat forever and three cached filters cover every path.
    private val blurFilters = HashMap<Float, BlurMaskFilter>()
    private fun blur(radiusPx: Float): BlurMaskFilter =
        blurFilters.getOrPut(radiusPx) { BlurMaskFilter(radiusPx, BlurMaskFilter.Blur.NORMAL) }

    private var rippleKey: com.infikey.layout.Key? = null
    private var rippleAlpha = 0f

    // touch state
    private var activeKey: com.infikey.layout.Key? = null
    private var downTime = 0L
    private var longPressFired = false
    private var glideMode = false
    private var lastTouchAt = 0L
    // glide arming: a glide may only START after the finger moves past the
    // touch slop — arming it on ACTION_DOWN swallowed every plain tap
    private var glideArmed = false
    private var downX = 0f
    private var downY = 0f

    // hold-to-delete: the backspace key has no accents popup, so the generic
    // long-press path did NOTHING on it — holding deleted exactly one char
    private var repeatRunnable: Runnable? = null
    private var repeatDelay = 0L

    // glide trail (#3) — visible stroke that follows the finger
    private val trailPoints = mutableListOf<Pair<Float, Float>>()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // shape gestures (#74) — sampled touch path, classified on lift
    private val shapePoints = mutableListOf<Pair<Float, Float>>()

    /** Set once a swipe has acted or the finger left the key it started on —
     *  lifting the finger must then NOT also type that key (the reported
     *  "swipes type keys": sliding off space/backspace typed whatever the
     *  finger crossed on the way). */
    private var gestureConsumed = false

    // spacebar slide (#12) — continuous slide moves the caret
    private var slideLastX = Float.NaN
    private var slideAccum = 0f

    // swipe-to-delete (#23) — slide left on backspace wipes word after word
    private var backspaceLastX = Float.NaN
    private var backspaceAccum = 0f

    private val powerSave: Boolean
        get() = (context.getSystemService(android.os.PowerManager::class.java))?.isPowerSaveMode == true
    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 == null) return false
            val dy = e2.y - e1.y
            val dx = e2.x - e1.x
            return when {
                // swipe down anywhere → hide keyboard
                dy > 120 && abs(dy) > abs(dx) * 1.6f -> {
                    gestureConsumed = true
                    callbacks?.onHideRequest(); true
                }
                // horizontal swipes on space / delete handled via active key at fling start
                else -> horizontalGesture(e1, dx)
            }
        }

        private fun horizontalGesture(e1: MotionEvent, dx: Float): Boolean {
            val k = keyRects.firstOrNull { it.first.contains(e1.x, e1.y) }?.second
            return when {
                // cursor drag on spacebar (#12): slide left/right moves the caret
                k?.action == com.infikey.layout.KeyAction.SPACE && dx < -60 &&
                    prefs.feature("cursor_drag") -> { gestureCursor(-1); true }
                k?.action == com.infikey.layout.KeyAction.SPACE && dx > 60 &&
                    prefs.feature("cursor_drag") -> { gestureCursor(1); true }
                k?.action == com.infikey.layout.KeyAction.BACKSPACE && dx < -60 -> {
                    // delete-word (#18) unless continuous swipe-to-delete (#23) owns the gesture
                    if (!prefs.feature("swipe_delete") && prefs.feature("delete_word")) {
                        gestureConsumed = true
                        callbacks?.onKey("delete_word", com.infikey.layout.KeyAction.NONE)
                    }
                    true
                }
                else -> false
            }
        }

        private fun gestureCursor(dir: Int) {
            // the continuous slide may already have moved the caret this gesture
            if (gestureConsumed) return
            gestureConsumed = true
            callbacks?.onKey(if (dir < 0) "cursor_left" else "cursor_right", com.infikey.layout.KeyAction.NONE)
        }
    })

    private val longPressRunnable = Runnable {
        val k = activeKey ?: return@Runnable
        if (k.action == com.infikey.layout.KeyAction.BACKSPACE) {
            // hold = continuous delete, accelerating — the standard keyboard
            // behavior that was completely missing on this key
            longPressFired = true
            haptic()
            startRepeat()
        } else showPopup(k)
    }

    init {
        // BlurMaskFilter draws on the hardware canvas since API 28 (P); before
        // that it needs a software layer. The unconditional software layer
        // pushed EVERY frame — 30+ blurred key shadows per redraw — through
        // the CPU, which is what made the keys feel laggy/janky to type on.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) setLayerType(LAYER_TYPE_SOFTWARE, null)
        contentDescription = "InfiKey keyboard" // TalkBack announcement
        textPaint.textAlign = Paint.Align.CENTER
        hintTextPaint.textAlign = Paint.Align.CENTER
        hintTextPaint.textSize = resources.displayMetrics.density * 9f
        ripplePaint.style = Paint.Style.FILL
        refreshTypeface()
    }

    /** Hold-backspace loop: repeats the delete faster the longer it holds. */
    private fun startRepeat() {
        stopRepeat()
        repeatDelay = 55L
        val r = object : Runnable {
            override fun run() {
                callbacks?.onKey("", com.infikey.layout.KeyAction.BACKSPACE)
                repeatDelay = maxOf(25L, repeatDelay - 3L) // accelerate, floor at 25 ms
                postDelayed(this, repeatDelay)
            }
        }
        repeatRunnable = r
        postDelayed(r, repeatDelay)
    }

    private fun stopRepeat() {
        repeatRunnable?.let { removeCallbacks(it) }
        repeatRunnable = null
    }

    fun refreshTypeface() {
        val tf: Typeface? = runCatching {
            com.infikey.Global.fonts.typeface(prefs.fontId)
        }.getOrNull()
        // Indic font pack (#40): the system Noto faces shape every Indic script
        // correctly — prefer them over a user font that may miss the glyphs
        val id = layout?.id
        val chosen = if (prefs.feature("indic_fonts") && id != null && id in INDIC_IDS)
            Typeface.create("sans-serif", Typeface.NORMAL) else tf
        textPaint.typeface = chosen
        hintTextPaint.typeface = chosen
        invalidate()
    }

    fun setLayout(l: com.infikey.layout.Layout) {
        // number row toggle (#1): prepend digits to any letter layout
        layout = if (prefs.numberRow && l.id != "numpad" && !l.id.startsWith("_symbols"))
            withNumberRow(l) else l
        // letters↔symbols both have 4 rows → identical measured height →
        // onSizeChanged never fires → the previous layout's key rects lingered
        // and the symbols page never appeared. Recompute whenever sized.
        if (width > 0 && height > 0) computeKeyRects(width, height)
        requestLayout()
        invalidate()
    }

    private fun withNumberRow(l: com.infikey.layout.Layout): com.infikey.layout.Layout {
        if (l.main.firstOrNull()?.keys?.firstOrNull()?.label == "1") return l
        val digits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            .map { com.infikey.layout.Key(it, width = 1f) }
        return l.copy(main = listOf(com.infikey.layout.row(*digits.toTypedArray())) + l.main)
    }

    fun setCapsState(shift: Boolean, locked: Boolean) {
        shiftOn = shift
        capsLocked = locked
        invalidate()
    }

    fun setOneHanded(mode: String) {
        oneHandedDock = when (mode) {
            "left" -> -1f
            "right" -> 1f
            else -> 0f
        }
        // the dock is baked into the key rects — recompute, or the keyboard
        // keeps drawing (and hit-testing) at the old position
        if (width > 0 && height > 0) computeKeyRects(width, height)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val d = resources.displayMetrics.density
        // sync the gap with computeKeyRects BEFORE measuring height: on the
        // first layout pass the field is still 0, which produced a keyboard
        // measured without row gaps and keys drawn a few dp too flat
        gap = d * 4f
        val rows = layout?.main?.size ?: 4
        val rowH = d * 52f
        val h = (rows * rowH + (rows + 1) * gap + d * 8).toInt()
        setMeasuredDimension(w, h.coerceAtMost((d * 420).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        computeKeyRects(w, h)
    }

    private fun computeKeyRects(w: Int, h: Int) {
        keyRects.clear()
        keyShapePath = null // geometry changed — the idle-aurora shape rebuilds on next draw
        val l = layout ?: return
        val d = resources.displayMetrics.density
        gap = d * 4f
        keyH = (h - (l.main.size + 1) * gap - d * 8) / l.main.size
        val margin = d * 3f
        // one-handed (#68): narrow the rows to 88% and DOCK to the chosen edge.
        // The old translate-the-rects approach pushed the outer keys off-screen
        // — invisible and untappable.
        val full = w - 2 * margin
        val usable = if (oneHandedDock == 0f) full else full * 0.88f
        var x = margin + (if (oneHandedDock > 0) full - usable else 0f)
        var y = gap + d * 4
        for (row in l.main) {
            val totalWeight = row.keys.sumOf { it.width.toDouble() }.toFloat()
            var cx = x
            for (key in row.keys) {
                val kw = usable * (key.width / totalWeight) - gap
                keyRects.add(RectF(cx, y, cx + kw, y + keyH) to key)
                cx += kw + gap
            }
            y += keyH + gap
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val radius = theme.radiusDp * d

        // keyboard background
        bgPaint.color = theme.bg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        drawBackgroundImage(canvas, radius)

        for ((rect, key) in keyRects) {
            val special = key.isSpecial
            val fill = if (special) keySpecialFill else keyFill
            val base = if (special) theme.keySpecial else theme.key
            fill.color = base

            // soft neumorphic shadow (#71) — togglable flat rendering
            if (prefs.feature("neumorphic")) {
                shadowPaint.color = base
                shadowPaint.maskFilter = blur(d * 3f)
                canvas.drawRoundRect(rect, radius, radius, shadowPaint)
            }
            canvas.drawRoundRect(rect, radius, radius, fill)

            if (key.action == com.infikey.layout.KeyAction.SHIFT && (shiftOn || capsLocked)) {
                accentPaint.color = if (capsLocked) theme.accent else theme.accent2
                canvas.drawRoundRect(rect, radius, radius, accentPaint)
            }
            if (key == rippleKey && rippleAlpha > 0) {
                // press animation styles (#58): glow / ripple / bounce / retro
                when (prefs.pressAnim) {
                    "glow", "bounce" -> {
                        ripplePaint.color = withAlpha(theme.accent, rippleAlpha)
                        ripplePaint.maskFilter = blur(d * 9f)
                    }
                    "retro" -> {
                        ripplePaint.color = withAlpha(theme.accent2, 0.85f)
                        ripplePaint.maskFilter = null
                    }
                    else -> {
                        ripplePaint.color = withAlpha(theme.accent, rippleAlpha)
                        ripplePaint.maskFilter = null
                    }
                }
                canvas.drawRoundRect(rect, radius, radius, ripplePaint)
            }

            // label
            textPaint.color = theme.text
            textPaint.textSize = if (special) d * 14f else d * 21f
            val label = displayLabel(key)
            val cx = rect.centerX()
            // true vertical centering: ascent is negative, descent positive,
            // so the baseline sits half a glyph-height below the key centre
            val cy = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
            canvas.drawText(label, cx, cy, textPaint)
            if (prefs.feature("long_press_popups") && key.popups.isNotEmpty() && !special) {
                hintTextPaint.color = if (prefs.feature("accessibility")) theme.text else theme.hint
                canvas.drawText(key.popups.first(), rect.right - d * 8, rect.top + d * 12, hintTextPaint)
            }
        }

        drawGlideTrail(canvas, d)
        drawIdleAurora(canvas, radius, d)
    }

    /** Fading accent stroke following the glide path (#3). */
    private fun drawGlideTrail(canvas: Canvas, d: Float) {
        if (!glideMode || trailPoints.size < 2 || powerSave) return
        val path = Path()
        trailPoints.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        trailPaint.strokeWidth = d * 5f
        trailPaint.color = theme.accent
        trailPaint.alpha = 150
        canvas.drawPath(path, trailPaint)
    }

    /** Idle delight (#82) — replaces the old flat breathing glow with an
     *  "aurora" drift that fits the Obsidian Aurora theme: one violet→mint
     *  gradient band travels diagonally across the keyboard, clipped to the
     *  key shapes so keys catch the light as it passes (the keyboard
     *  backlight-wave look). Cached shader + matrix + combined key path keep
     *  every frame allocation-free. Paused in power saver and while gliding. */
    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auroraMatrix = android.graphics.Matrix()
    private var auroraShader: LinearGradient? = null
    private var auroraAccent = 0
    private var keyShapePath: Path? = null

    private fun drawIdleAurora(canvas: Canvas, radius: Float, d: Float) {
        if (!prefs.idleEasterEgg || powerSave || glideMode || keyRects.isEmpty()) return
        val idleMs = System.currentTimeMillis() - lastTouchAt
        if (idleMs < 4000) return
        val w = width.toFloat(); val h = height.toFloat()
        val shape = keyShapePath ?: Path().also {
            for ((rect, _) in keyRects) it.addRoundRect(rect, radius, radius, Path.Direction.CW)
            keyShapePath = it
        }
        if (auroraShader == null || auroraAccent != theme.accent) {
            val band = w * 0.55f
            auroraShader = LinearGradient(
                -band, 0f, band, h,
                intArrayOf(
                    withAlpha(theme.accent, 0f), withAlpha(theme.accent, 88 / 255f),
                    withAlpha(theme.accent2, 88 / 255f), withAlpha(theme.accent2, 0f)
                ),
                null, Shader.TileMode.CLAMP
            )
            auroraPaint.shader = auroraShader
            auroraAccent = theme.accent
        }
        // one sweep every 6 s, crossing the whole keyboard
        val travel = (((idleMs % 6000) / 6000f) - 0.5f) * (w + h)
        auroraMatrix.reset()
        auroraMatrix.setTranslate(travel, 0f)
        auroraShader?.setLocalMatrix(auroraMatrix)
        canvas.save()
        canvas.clipPath(shape)
        canvas.drawRect(0f, 0f, w, h, auroraPaint)
        canvas.restore()
        postInvalidateOnAnimation()
    }

    private fun displayLabel(key: com.infikey.layout.Key): String = when (key.action) {
        com.infikey.layout.KeyAction.SPACE -> key.label
        com.infikey.layout.KeyAction.SHIFT -> "\u21E7" // caps state shows via the accent overlay
        else -> if (shiftOn && layout?.hasCase == true && key.label.length == 1) key.label.uppercase() else key.label
    }

    // decoded background, reused across frames — decodeFile + createScaledBitmap
    // inside onDraw re-read a multi-MP photo on EVERY touch move and janked
    // the whole keyboard (shortcut: the full-size image is decoded once;
    // upgrade path: sample-size decode for huge photos)
    private var bgCache: android.graphics.Bitmap? = null
    private var bgCacheKey: String? = null

    private fun drawBackgroundImage(canvas: Canvas, radius: Float) {
        val path = prefs.bgImagePath
        if (path.isEmpty()) return
        if (!prefs.feature("photo_keyboard")) return
        runCatching {
            // dim is paint alpha (cheap, live); blur changes need a re-scale
            val fx = prefs.feature("blur_dim")
            val key = "$path|${width}x$height|${if (fx) prefs.bgBlur else 0f}"
            if (key != bgCacheKey || bgCache == null) {
                val bmp = android.graphics.BitmapFactory.decodeFile(path) ?: return
                val pre = if (fx && prefs.bgBlur > 1f) {
                    val f = 1f / (prefs.bgBlur / 4f).coerceIn(1f, 16f)
                    android.graphics.Bitmap.createScaledBitmap(
                        bmp, (bmp.width * f).toInt().coerceAtLeast(1),
                        (bmp.height * f).toInt().coerceAtLeast(1), true
                    )
                } else bmp
                val scaled = android.graphics.Bitmap.createScaledBitmap(pre, width, height, true)
                if (pre !== bmp) pre.recycle()
                bmp.recycle()
                bgCache?.recycle()
                bgCache = scaled
                bgCacheKey = key
            }
            val dim = if (fx) prefs.bgDim else 0f
            bgDrawPaint.alpha = ((1f - dim) * 255).toInt()
            canvas.save()
            bgClipPath.reset()
            fullRect.set(0f, 0f, width.toFloat(), height.toFloat())
            bgClipPath.addRoundRect(fullRect, radius, radius, Path.Direction.CW)
            canvas.clipPath(bgClipPath)
            canvas.drawBitmap(bgCache!!, 0f, 0f, bgDrawPaint)
            canvas.restore()
        }.onFailure { Log.w(TAG, "bg image failed", it) }
    }

    override fun onDetachedFromWindow() {
        bgCache?.recycle()
        bgCache = null
        bgCacheKey = null
        blurFilters.clear()
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        ((alpha * 255).toInt() shl 24) or (color and 0xFFFFFF)

    // ---- touch ----

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            // a stale long-press popup or repeat loop must never linger over
            // fresh touches
            popup?.dismiss()
            stopRepeat()
            gestureConsumed = false
            downX = event.x
            downY = event.y
            // ARM a glide instead of starting it: GlideTracker.finish() needs
            // 2+ letters, so starting on DOWN turned every plain tap into a
            // no-op — the reported "keys of the keyboard are not working".
            glideArmed = prefs.glideEnabled && run {
                val k = keyRects.firstOrNull { it.first.contains(event.x, event.y) }?.second
                k != null && !k.isSpecial && k.label.length == 1
            }
        }
        if (glideMode) return handleGlide(event)

        gestureDetector.onTouchEvent(event)
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchAt = System.currentTimeMillis()
                activeKey = keyRects.firstOrNull { it.first.contains(event.x, event.y) }?.second
                downTime = System.currentTimeMillis()
                longPressFired = false
                trailPoints.clear()
                shapePoints.clear()
                shapePoints.add(event.x to event.y)
                slideLastX = event.x
                slideAccum = 0f
                activeKey?.let { ripple(it); haptic(); if (prefs.keySound) click() }
                backspaceLastX = event.x
                backspaceAccum = 0f
                if (prefs.feature("long_press_popups")) postDelayed(longPressRunnable, 380)
            }
            MotionEvent.ACTION_MOVE -> {
                // a glide begins only once the finger actually travels —
                // until then this is still a candidate tap on the key
                if (glideArmed && !glideMode && prefs.glideEnabled &&
                    kotlin.math.hypot(
                        (event.x - downX).toDouble(),
                        (event.y - downY).toDouble()
                    ) > resources.displayMetrics.density * 18f
                ) {
                    glideArmed = false
                    glideMode = true
                    removeCallbacks(longPressRunnable)
                    stopRepeat()
                    popup?.dismiss()
                    activeKey = null
                    rippleKey = null
                    trailPoints.clear()
                    invalidate()
                    callbacks?.onGlideStart(event.x, event.y)
                    return handleGlide(event)
                }
                val now = keyRects.firstOrNull { it.first.contains(event.x, event.y) }?.second
                // past the tap slop this is a swipe, not a tap: the key that
                // gets fired on lift must be suppressed (cursor-drag slides,
                // swipe-to-delete and shape gestures still do their own work)
                if (!glideMode && kotlin.math.hypot(
                        (event.x - downX).toDouble(),
                        (event.y - downY).toDouble()
                    ) > resources.displayMetrics.density * 18f
                ) gestureConsumed = true
                if (now != activeKey) {
                    removeCallbacks(longPressRunnable)
                    stopRepeat()
                    activeKey = now
                    activeKey?.let { ripple(it) }
                }
                if (trailPoints.isEmpty() ||
                    (kotlin.math.hypot(
                        (event.x - trailPoints.last().first).toDouble(),
                        (event.y - trailPoints.last().second).toDouble()
                    ) > 8)
                ) trailPoints.add(event.x to event.y)
                if (shapePoints.size < 64) shapePoints.add(event.x to event.y)
                // spacebar slide (#12): sliding on space moves the caret
                if (activeKey?.action == com.infikey.layout.KeyAction.SPACE &&
                    !slideLastX.isNaN()
                ) {
                    slideAccum += event.x - slideLastX
                    slideLastX = event.x
                    if (prefs.feature("cursor_drag")) {
                        val step = resources.displayMetrics.density * 34f
                        while (slideAccum > step) {
                            callbacks?.onKey("cursor_right", com.infikey.layout.KeyAction.NONE)
                            slideAccum -= step
                        }
                        while (slideAccum < -step) {
                            callbacks?.onKey("cursor_left", com.infikey.layout.KeyAction.NONE)
                            slideAccum += step
                        }
                    } else slideAccum = 0f
                }
                // swipe-to-delete (#23): slide left on backspace wipes fast
                if (activeKey?.action == com.infikey.layout.KeyAction.BACKSPACE &&
                    !backspaceLastX.isNaN()
                ) {
                    val dxm = event.x - backspaceLastX
                    if (dxm < 0) {
                        backspaceAccum -= dxm
                        // a leftward slide is the swipe gesture — cancel the
                        // hold-repeat so the two delete paths never double-fire
                        removeCallbacks(longPressRunnable)
                        stopRepeat()
                    } else backspaceAccum = 0f
                    backspaceLastX = event.x
                    if (prefs.feature("swipe_delete")) {
                        val step = resources.displayMetrics.density * 60f
                        while (backspaceAccum > step) {
                            callbacks?.onKey("delete_word", com.infikey.layout.KeyAction.NONE)
                            backspaceAccum -= step
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                stopRepeat()
                glideArmed = false
                val k = activeKey
                activeKey = null
                rippleKey = null
                trailPoints.clear()
                val shape = if (prefs.shapeGestures && shapePoints.size >= 5) classifyShape(shapePoints) else null
                shapePoints.clear()
                if (shape != null) {
                    callbacks?.onShape(shape)
                } else if (!longPressFired && !gestureConsumed && k != null) {
                    fireKey(k)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                stopRepeat()
                glideArmed = false
                activeKey = null
                rippleKey = null
                invalidate()
            }
        }
        return true
    }

    private fun handleGlide(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_MOVE -> {
                // keep the visible trail in sync with the glide path —
                // the normal MOVE branch no longer runs once gliding
                if (trailPoints.isEmpty() ||
                    (kotlin.math.hypot(
                        (event.x - trailPoints.last().first).toDouble(),
                        (event.y - trailPoints.last().second).toDouble()
                    ) > 8)
                ) trailPoints.add(event.x to event.y)
                invalidate()
                callbacks?.onGlideMove(event.x, event.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                if (glideMode) {
                    glideMode = false
                    trailPoints.clear()
                    invalidate()
                    callbacks?.onGlideEnd(event.action == MotionEvent.ACTION_CANCEL)
                }
        }
        return true
    }

    /** Letter key under a point — the glide tracker's lookup. */
    fun letterUnder(x: Float, y: Float): String? =
        keyRects.firstOrNull {
            it.first.contains(x, y) &&
                it.second.action == com.infikey.layout.KeyAction.CHAR &&
                it.second.label.length == 1
        }?.second?.label

    private fun ripple(k: com.infikey.layout.Key) {
        rippleKey = k
        rippleAlpha = 0.55f
        invalidate()
    }

    private fun fireKey(k: com.infikey.layout.Key) {
        val out = if (shiftOn && layout?.hasCase == true && k.label.length == 1 && k.action == com.infikey.layout.KeyAction.CHAR)
            k.label.uppercase() else k.output
        callbacks?.onKey(out, k.action)
        if (k.action == com.infikey.layout.KeyAction.CHAR && shiftOn && !capsLocked) {
            shiftOn = false
            invalidate()
        }
    }

    private fun haptic() {
        if (!prefs.haptics) return
        runCatching {
            val v = context.getSystemService(Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                v.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(12)
        }
    }

    private fun click() {
        // sound packs (#59)
        val fx = when (prefs.soundPack) {
            "silent" -> return
            "mechanical" -> android.media.AudioManager.FX_KEY_CLICK
            "typewriter" -> android.media.AudioManager.FX_KEYPRESS_DELETE
            "pop" -> android.media.AudioManager.FX_KEYPRESS_SPACEBAR
            else -> android.media.AudioManager.FX_KEYPRESS_STANDARD
        }
        runCatching {
            val am = context.getSystemService(android.media.AudioManager::class.java) ?: return
            am.playSoundEffect(fx, 0.6f)
        }
    }

    /** Classifies the sampled touch path: "^" opens AI, circle selects all (#74). */
    private fun classifyShape(pts: List<Pair<Float, Float>>): String? {
        val dp = resources.displayMetrics.density
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val cx = xs.average(); val cy = ys.average()
        var total = 0f
        var prevA = Float.NaN
        for ((x, y) in pts) {
            val a = Math.atan2((y - cy).toDouble(), (x - cx).toDouble()).toFloat()
            if (!prevA.isNaN()) {
                var da = a - prevA
                if (da > Math.PI) da -= 2 * Math.PI.toFloat()
                if (da < -Math.PI) da += 2 * Math.PI.toFloat()
                total += da
            }
            prevA = a
        }
        if (Math.abs(total) > Math.PI * 1.6) return "circle"
        val minY = ys.min()
        val iMin = ys.indexOf(minY)
        if (iMin in 1 until pts.size - 1 &&
            (ys[0] - minY) > 110 * dp && (ys.last() - minY) > 110 * dp &&
            abs(xs.last() - xs.first()) < 150 * dp
        ) return "caret"
        return null
    }

    // ---- popups ----

    private var popup: android.widget.PopupWindow? = null

    private fun showPopup(k: com.infikey.layout.Key?) {
        if (k == null || k.popups.isEmpty()) return
        longPressFired = true
        haptic()
        val d = resources.displayMetrics.density
        val holder = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setBackgroundColor(withAlpha(theme.keySpecial, 1f))
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        val labels = if (layout?.hasCase == true && shiftOn) k.popups.map { it.uppercase() } else k.popups
        for (alt in labels) {
            holder.addView(android.widget.TextView(context).apply {
                text = alt
                textSize = 22f
                setTextColor(theme.text)
                typeface = textPaint.typeface
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                setOnClickListener {
                    callbacks?.onKey(alt, com.infikey.layout.KeyAction.CHAR)
                    popup?.dismiss()
                }
            })
        }
        popup = android.widget.PopupWindow(holder, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(withAlpha(theme.key, 1f)))
            isOutsideTouchable = true
            val rect = keyRects.firstOrNull { it.second == k }
            if (rect != null) {
                // measure first: the old code used the not-yet-laid-out popup
                // height (0) and anchored to the keyboard's BOTTOM edge, so
                // popups landed rows away from the pressed key
                holder.measure(
                    android.view.View.MeasureSpec.UNSPECIFIED,
                    android.view.View.MeasureSpec.UNSPECIFIED
                )
                val pw = holder.measuredHeight
                val px = minOf(
                    rect.first.left.toInt(),
                    this@KeyboardView.width - holder.measuredWidth - (4 * d).toInt()
                ).coerceAtLeast((4 * d).toInt())
                // try to float the popup just above the key; fall back to
                // below it when there is no room left at the top of the window
                val above = rect.first.top.toInt() - pw - (6 * d).toInt()
                val py = if (above >= 0) above else rect.first.bottom.toInt() + (6 * d).toInt()
                // showAsDropDown places the popup at anchor.bottom + yoff
                showAsDropDown(this@KeyboardView, px, py - this@KeyboardView.height)
            }
        }
        holder.startAnimation(AnimationUtils.loadAnimation(context, android.R.anim.fade_in))
    }
}
