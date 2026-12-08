package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class CycleArrowView(context: Context, private val strokeDp: Float = 1.6f) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#D4D4D4")
    }
    private val rect = RectF()
    private val headPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        paint.strokeWidth = strokeDp * dp
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.32f
        if (r <= 0f) return

        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 198f, 132f, false, paint)
        canvas.drawArc(rect, 18f, 132f, false, paint)

        val headLen = r * 0.44f
        drawArrowHead(canvas, cx, cy, r, 330.0, headLen)
        drawArrowHead(canvas, cx, cy, r, 150.0, headLen)
    }

    private fun drawArrowHead(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        angleDeg: Double,
        headLen: Float
    ) {
        val rad = Math.toRadians(angleDeg)
        val tipX = cx + (r * cos(rad)).toFloat()
        val tipY = cy + (r * sin(rad)).toFloat()
        val tangentDeg = angleDeg + 90.0
        val w1 = Math.toRadians(tangentDeg - 142.0)
        val w2 = Math.toRadians(tangentDeg + 142.0)

        headPath.reset()
        headPath.moveTo(tipX + (headLen * cos(w1)).toFloat(), tipY + (headLen * sin(w1)).toFloat())
        headPath.lineTo(tipX, tipY)
        headPath.lineTo(tipX + (headLen * cos(w2)).toFloat(), tipY + (headLen * sin(w2)).toFloat())
        canvas.drawPath(headPath, paint)
    }
}

class CddaImeService : InputMethodService() {

    companion object {
        @Volatile
        var activeInstance: CddaImeService? = null
    }

    private var rootContainer: FrameLayout? = null
    private var heightSpacer: View? = null
    private var floatingPanel: LinearLayout? = null
    private var dragCircle: View? = null

    private var shiftOn = false
    private var numMode = false
    private var rightNumpadMode = false

    private val mainKeyViews = mutableListOf<Pair<TextView, KeyDef>>()
    private val rightKeyViews = mutableListOf<Pair<TextView, RightKeyDef>>()
    private val customKeyViews = mutableListOf<TextView>()
    private val customDefaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
    private val kcm by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    private data class KeyDef(
        val normalLabel: String,
        val shiftLabel: String = normalLabel,
        val numLabel: String = normalLabel,
        val normalAction: () -> Unit,
        val shiftAction: () -> Unit = normalAction,
        val numAction: () -> Unit = normalAction,
        val weight: Float = 1f,
        val isModifier: Boolean = false,
        val isFunc: Boolean = false
    )

    private data class RightKeyDef(
        val arrowLabel: String,
        val numpadLabel: String,
        val arrowAction: (() -> Unit)?,
        val numpadAction: (() -> Unit)?,
        val isToggle: Boolean = false,
        val isFunc: Boolean = false
    )

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    fun showFromBall() {
        requestShowSelf(0)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateInputView(): View {
        val dm = resources.displayMetrics
        val dp = dm.density
        fun px(v: Int) = (v * dp).toInt()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        rootContainer = root

        val spacer = View(this).apply {
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(1, (dm.heightPixels * 0.92f).toInt())
        }
        heightSpacer = spacer
        root.addView(spacer)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(5), px(8), px(8))
        }
        floatingPanel = panel

        // 顶部栏：[深色拖动圆点] [间距] [双箭头循环切换] ---- [空白可拖区] ---- [✕ 收起变成球]
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                px(24)
            ).apply { bottomMargin = px(4) }
        }

        val circle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(14), px(14)).apply {
                leftMargin = px(2)
                rightMargin = px(14)
            }
        }
        dragCircle = circle
        header.addView(circle)

        val switchBtn = CycleArrowView(this, 1.5f).apply {
            layoutParams = LinearLayout.LayoutParams(px(22), px(22))
            setOnClickListener {
                if (Settings.canDrawOverlays(this@CddaImeService)) {
                    getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                        .edit().putBoolean("ball_mode", true).apply()
                    FloatingSwitcherService.sendAction(
                        this@CddaImeService,
                        FloatingSwitcherService.ACTION_SHOW_BALL
                    )
                }
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }
        header.addView(switchBtn)

        val dragSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        header.addView(dragSpacer)

        val btnHide = TextView(this).apply {
            text = "✕"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#BBBBBB"))
            setPadding(px(10), 0, px(4), 0)
            setOnClickListener {
                if (Settings.canDrawOverlays(this@CddaImeService)) {
                    getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                        .edit().putBoolean("ball_mode", true).apply()
                    FloatingSwitcherService.sendAction(
                        this@CddaImeService,
                        FloatingSwitcherService.ACTION_SHOW_BALL
                    )
                }
                requestHideSelf(0)
            }
        }
        header.addView(btnHide)
        panel.addView(header)

        var downRawX = 0f
        var downRawY = 0f
        var startTx = 0f
        var startTy = 0f
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)

        val dragTouchListener = View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startTx = panel.translationX
                    startTy = panel.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxLeft = -(root.width - panel.width).toFloat().coerceAtLeast(0f)
                    val maxUp = -(root.height - panel.height).toFloat().coerceAtLeast(0f)
                    panel.translationX = (startTx + (ev.rawX - downRawX)).coerceIn(maxLeft, 0f)
                    panel.translationY = (startTy + (ev.rawY - downRawY)).coerceIn(maxUp, 0f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit()
                        .putFloat("pos_tx", panel.translationX)
                        .putFloat("pos_ty", panel.translationY)
                        .apply()
                    root.requestLayout()
                    true
                }
                else -> false
            }
        }
        circle.setOnTouchListener(dragTouchListener)
        dragSpacer.setOnTouchListener(dragTouchListener)

        customKeyViews.clear()
        val customRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = px(6) }
        }
        for (i in 0..7) {
            val tv = TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(Color.parseColor("#EAEAEA"))
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(0, px(30), 1f).apply {
                    leftMargin = px(2)
                    rightMargin = px(2)
                }
                setOnClickListener {
                    val p = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                    val raw = p.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
                    runCustomAction(raw)
                }
            }
            customKeyViews.add(tv)
            customRow.addView(tv)
        }
        panel.addView(customRow)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val leftBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3.65f)
        }

        val gap = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(12), ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val rightBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f)
        }

        body.addView(leftBlock)
        body.addView(gap)
        body.addView(rightBlock)
        panel.addView(body)

        mainKeyViews.clear()
        val leftRows = listOf(
            listOf(
                KeyDef("Tab", "BTab", "Tab", { sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB) }, { sendShiftTab() }, weight = 1.35f, isFunc = true),
                letterKey('q', '1'), letterKey('w', '2'), letterKey('e', '3'),
                letterKey('r', '4'), letterKey('t', '5'), letterKey('y', '6'),
                letterKey('u', '7'), letterKey('i', '8'), letterKey('o', '9'),
                letterKey('p', '0'),
                specialKey("⌫", KeyEvent.KEYCODE_DEL, 1.35f, isFunc = true)
            ),
            listOf(
                specialKey("Esc", KeyEvent.KEYCODE_ESCAPE, 1.4f, isFunc = true),
                letterKey('a', '!'), letterKey('s', '@'), letterKey('d', '#'),
                letterKey('f', '$'), letterKey('g', '%'), letterKey('h', '^'),
                letterKey('j', '&'), letterKey('k', '*'), letterKey('l', '('),
                charKey(';', ':', ')'),
                specialKey("↵", KeyEvent.KEYCODE_ENTER, 1.55f, isFunc = true)
            ),
            listOf(
                shiftKey(),
                letterKey('z', '-'), letterKey('x', '_'), letterKey('c', '='),
                letterKey('v', '+'), letterKey('b', '['), letterKey('n', ']'),
                letterKey('m', '{'),
                charKey(',', '<', '}'),
                charKey('.', '>', '|'),
                charKey('/', '?', '"')
            ),
            listOf(
                modeKey(),
                charKey('\\', '|', '~'),
                specialKey("空格", KeyEvent.KEYCODE_SPACE, 4.6f, isFunc = true),
                charKey('\'', '"', '`'),
                charKey('<', '<', ':'),
                charKey('>', '>', '?')
            )
        )

        for (row in leftRows) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = px(4) }
            }
            for (kd in row) {
                val tv = TextView(this).apply {
                    gravity = Gravity.CENTER
                    textSize = 13f
                    setTextColor(Color.parseColor("#EDEDED"))
                    isSingleLine = true
                    layoutParams = LinearLayout.LayoutParams(0, px(34), kd.weight).apply {
                        leftMargin = px(2)
                        rightMargin = px(2)
                    }
                    setOnClickListener {
                        when {
                            kd.isModifier -> kd.normalAction()
                            numMode -> kd.numAction()
                            shiftOn -> {
                                kd.shiftAction()
                                shiftOn = false
                                refreshKeys()
                            }
                            else -> kd.normalAction()
                        }
                    }
                }
                mainKeyViews.add(tv to kd)
                rowLayout.addView(tv)
            }
            leftBlock.addView(rowLayout)
        }

        rightKeyViews.clear()
        val rightRows = listOf(
            listOf(
                RightKeyDef("PgUp", "7", { sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP) }, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_7) }, isFunc = true),
                RightKeyDef("PgDn", "8", { sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN) }, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_8) }, isFunc = true),
                RightKeyDef("1-9", "9", { toggleRightNumpad() }, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_9) }, isToggle = true, isFunc = true)
            ),
            listOf(
                RightKeyDef("", "4", null, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_4) }),
                RightKeyDef("", "5", null, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_5) }),
                RightKeyDef("", "6", null, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_6) })
            ),
            listOf(
                RightKeyDef("", "1", null, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_1) }),
                RightKeyDef("↑", "2", { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP) }, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_2) }, isFunc = true),
                RightKeyDef("", "3", null, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_3) })
            ),
            listOf(
                RightKeyDef("←", "0", { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT) }, { sendDownUpKeyEvents(KeyEvent.KEYCODE_NUMPAD_0) }, isFunc = true),
                RightKeyDef("↓", ".", { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN) }, { sendChar('.') }, isFunc = true),
                RightKeyDef("→", "方向", { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT) }, { toggleRightNumpad() }, isToggle = true, isFunc = true)
            )
        )

        for (row in rightRows) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = px(4) }
            }
            for (rk in row) {
                val tv = TextView(this).apply {
                    gravity = Gravity.CENTER
                    textSize = 12f
                    setTextColor(Color.parseColor("#EDEDED"))
                    isSingleLine = true
                    layoutParams = LinearLayout.LayoutParams(0, px(34), 1f).apply {
                        leftMargin = px(2)
                        rightMargin = px(2)
                    }
                    setOnClickListener {
                        if (rightNumpadMode) rk.numpadAction?.invoke() else rk.arrowAction?.invoke()
                    }
                }
                rightKeyViews.add(tv to rk)
                rowLayout.addView(tv)
            }
            rightBlock.addView(rowLayout)
        }

        val panelParams = FrameLayout.LayoutParams(
            px(580),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply {
            rightMargin = px(12)
            bottomMargin = px(12)
        }
        root.addView(panel, panelParams)

        applyAppearance()
        refreshKeys()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyAppearance()
        refreshKeys()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // 键盘打开时，自动把悬浮球藏起来不遮挡视线
        if (FloatingSwitcherService.isServiceRunning) {
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_HIDE_BALL)
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        // 键盘收起时，如果开启了悬浮球模式，自动把球显示出来
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        if (Settings.canDrawOverlays(this) && prefs.getBoolean("ball_mode", false)) {
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_SHOW_BALL)
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val root = rootContainer ?: return
        val panel = floatingPanel ?: return
        val h = root.height
        if (h <= 0) return

        outInsets.contentTopInsets = h
        outInsets.visibleTopInsets = h
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION

        val loc = IntArray(2)
        panel.getLocationInWindow(loc)
        outInsets.touchableRegion.set(
            loc[0],
            loc[1],
            loc[0] + panel.width,
            loc[1] + panel.height
        )
    }

    private fun toggleRightNumpad() {
        rightNumpadMode = !rightNumpadMode
        refreshKeys()
    }

    private fun applyAppearance() {
        val panel = floatingPanel ?: return
        val root = rootContainer ?: return
        val spacer = heightSpacer ?: return
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val scalePct = prefs.getInt("scale_pct", 100).coerceIn(70, 130)
        val dm = resources.displayMetrics
        val dp = dm.density

        val spLp = spacer.layoutParams
        val targetH = (dm.heightPixels * 0.92f).toInt()
        if (spLp.height != targetH) {
            spLp.height = targetH
            spacer.layoutParams = spLp
        }

        val bgAlpha = (alphaPct * 255 / 100).coerceIn(30, 245)
        panel.background = GradientDrawable().apply {
            setColor(Color.argb(bgAlpha, 16, 16, 16))
            cornerRadius = 10f * dp
            setStroke((1 * dp).toInt(), Color.argb((bgAlpha + 40).coerceAtMost(255), 95, 95, 95))
        }

        dragCircle?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb((bgAlpha + 85).coerceAtMost(255), 35, 35, 35))
            setStroke((1.5f * dp).toInt(), Color.argb((bgAlpha + 70).coerceAtMost(255), 130, 130, 130))
        }

        val baseWidth = (580 * dp * scalePct / 100f).toInt()
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        lp.width = baseWidth.coerceAtMost(dm.widthPixels - (16 * dp).toInt())
        panel.layoutParams = lp

        root.post {
            val maxLeft = -(root.width - panel.width).toFloat().coerceAtLeast(0f)
            val maxUp = -(root.height - panel.height).toFloat().coerceAtLeast(0f)
            panel.translationX = prefs.getFloat("pos_tx", 0f).coerceIn(maxLeft, 0f)
            panel.translationY = prefs.getFloat("pos_ty", 0f).coerceIn(maxUp, 0f)
            root.requestLayout()
        }
    }

    private fun refreshKeys() {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
        val dp = resources.displayMetrics.density

        for ((i, tv) in customKeyViews.withIndex()) {
            val raw = prefs.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
            tv.text = raw.ifBlank { "空" }
            tv.background = GradientDrawable().apply {
                setColor(Color.argb(keyAlpha, 44, 44, 44))
                cornerRadius = 6f * dp
            }
        }

        for ((tv, kd) in mainKeyViews) {
            tv.text = when {
                numMode -> kd.numLabel
                shiftOn -> kd.shiftLabel
                else -> kd.normalLabel
            }
            val activeHighlight = (kd.normalLabel == "Shift" && shiftOn) || (kd.normalLabel == "123" && numMode)
            tv.background = GradientDrawable().apply {
                setColor(
                    when {
                        activeHighlight -> Color.argb(keyAlpha, 105, 105, 105)
                        kd.isFunc -> Color.argb(keyAlpha, 34, 34, 34)
                        else -> Color.argb(keyAlpha, 58, 58, 58)
                    }
                )
                if (activeHighlight) {
                    setStroke((1 * dp).toInt(), Color.argb(keyAlpha, 185, 185, 185))
                }
                cornerRadius = 6f * dp
            }
        }

        for ((tv, rk) in rightKeyViews) {
            val label = if (rightNumpadMode) rk.numpadLabel else rk.arrowLabel
            if (label.isEmpty()) {
                tv.visibility = View.INVISIBLE
            } else {
                tv.visibility = View.VISIBLE
                tv.text = label
                val highlightToggle = (rightNumpadMode && rk.numpadLabel == "方向")
                tv.background = GradientDrawable().apply {
                    setColor(
                        when {
                            highlightToggle -> Color.argb(keyAlpha, 105, 105, 105)
                            rk.isFunc -> Color.argb(keyAlpha, 34, 34, 34)
                            else -> Color.argb(keyAlpha, 58, 58, 58)
                        }
                    )
                    if (highlightToggle) {
                        setStroke((1 * dp).toInt(), Color.argb(keyAlpha, 185, 185, 185))
                    }
                    cornerRadius = 6f * dp
                }
            }
        }
    }

    private fun runCustomAction(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        when (trimmed.lowercase()) {
            "esc", "escape" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
            "tab" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
            "backtab", "shift+tab", "btab" -> sendShiftTab()
            "space", "空格" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_SPACE)
            "enter", "回车" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            "del", "backspace", "退格" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            "pgup" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP)
            "pgdn" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN)
            "up" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            "left" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            else -> {
                for (ch in trimmed) {
                    sendChar(ch)
                }
            }
        }
    }

    private fun letterKey(lower: Char, numChar: Char): KeyDef {
        val upper = lower.uppercaseChar()
        return KeyDef(
            normalLabel = lower.toString(),
            shiftLabel = upper.toString(),
            numLabel = numChar.toString(),
            normalAction = { sendChar(lower) },
            shiftAction = { sendChar(upper) },
            numAction = { sendChar(numChar) }
        )
    }

    private fun charKey(normal: Char, shift: Char, numChar: Char): KeyDef {
        return KeyDef(
            normalLabel = normal.toString(),
            shiftLabel = shift.toString(),
            numLabel = numChar.toString(),
            normalAction = { sendChar(normal) },
            shiftAction = { sendChar(shift) },
            numAction = { sendChar(numChar) }
        )
    }

    private fun specialKey(label: String, keyCode: Int, weight: Float = 1f, isFunc: Boolean = false): KeyDef {
        return KeyDef(
            normalLabel = label,
            normalAction = { sendDownUpKeyEvents(keyCode) },
            weight = weight,
            isFunc = isFunc
        )
    }

    private fun shiftKey() = KeyDef(
        normalLabel = "Shift",
        normalAction = {
            shiftOn = !shiftOn
            if (shiftOn) numMode = false
            refreshKeys()
        },
        weight = 1.45f,
        isModifier = true,
        isFunc = true
    )

    private fun modeKey() = KeyDef(
        normalLabel = "123",
        numLabel = "ABC",
        normalAction = {
            numMode = !numMode
            if (numMode) shiftOn = false
            refreshKeys()
        },
        weight = 1.35f,
        isModifier = true,
        isFunc = true
    )

    private fun sendShiftTab() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0))
    }

    private fun sendChar(ch: Char) {
        val ic = currentInputConnection ?: return
        val events = kcm.getEvents(charArrayOf(ch))
        if (events != null && events.isNotEmpty()) {
            for (ev in events) {
                ic.sendKeyEvent(ev)
            }
        } else {
            ic.commitText(ch.toString(), 1)
        }
    }
}
