package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextPaint
import android.view.Gravity
import android.view.HapticFeedbackConstants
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
import org.json.JSONObject
import kotlin.math.abs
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

class ModeCircleView(context: Context, private val filled: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCCCCC")
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.28f
        if (r <= 0f) return
        if (filled) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, r, paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.6f * dp
            canvas.drawCircle(cx, cy, r, paint)
        }
    }
}

class CddaImeService : InputMethodService() {

    companion object {
        @Volatile
        var activeInstance: CddaImeService? = null

        const val DEFAULT_LEFT_STR = "Esc Tab BackTab PgUp PgDn < > x X V @ M Y O C D N L H ; \" | $ ! S Z z b h j k l n q u y"
        const val DEFAULT_BOT_STR = "o m i e g d c s / a E f F w W T t r R p P B G \\ & * ( + _ = I U v , . ? Del Space Enter"
    }

    private var rootContainer: FrameLayout? = null
    private var heightSpacer: View? = null

    private var floatingPanel: LinearLayout? = null
    private var leftBar: LinearLayout? = null
    private var bottomBar: LinearLayout? = null
    private var numpadPopup: LinearLayout? = null
    private var actionPopup: LinearLayout? = null
    private var actionTitleView: TextView? = null
    private var btnSlimNumToggle: TextView? = null

    private var pendingEditMode = "bottom"
    private var pendingEditIndex = -1
    private var pendingEditValue = ""

    private var cddaSlimMode = false
    private var numpadPopupOpen = false
    private var shiftOn = false
    private var numMode = false
    private var rightNumpadMode = false

    private val mainKeyViews = mutableListOf<Pair<TextView, KeyDef>>()
    private val rightKeyViews = mutableListOf<Pair<TextView, RightKeyDef>>()
    private val customKeyViews = mutableListOf<TextView>()
    private val slimLeftBtnViews = mutableListOf<TextView>()
    private val slimBotBtnViews = mutableListOf<TextView>()
    private val numpadKeyViews = mutableListOf<Pair<TextView, Boolean>>()

    private val customDefaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
    private val kcm by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }
    private val mainHandler = Handler(Looper.getMainLooper())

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
        mainHandler.removeCallbacksAndMessages(null)
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    fun showFromBall() {
        requestShowSelf(0)
    }

    fun reloadAfterEdit() {
        mainHandler.post {
            rebuildSlimBars()
            applyAppearance()
            refreshKeys()
        }
    }

    private fun orientSuffix(): String {
        return if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "_land" else "_port"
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

        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        cddaSlimMode = prefs.getBoolean("cdda_slim_mode", false)

        buildFullPanel(root, dp, ::px)

        val lb = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(px(6), px(6), px(6), px(6))
        }
        leftBar = lb
        root.addView(
            lb,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            ).apply { leftMargin = px(8) }
        )

        val bb = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(px(6), px(6), px(6), px(6))
        }
        bottomBar = bb
        root.addView(
            bb,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = px(8) }
        )

        buildNumpadPopup(root, dp, ::px)
        buildActionPopup(root, dp, ::px)
        rebuildSlimBars()
        applyAppearance()
        refreshKeys()
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeUniversalDragListener(
        root: FrameLayout,
        target: View,
        prefBaseX: String,
        prefBaseY: String
    ): View.OnTouchListener {
        var downRawX = 0f
        var downRawY = 0f
        var startTx = 0f
        var startTy = 0f
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)

        return View.OnTouchListener { _, ev ->
            if (prefs.getBoolean("lock_position", false)) return@OnTouchListener false
            val suf = orientSuffix()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startTx = target.translationX
                    startTy = target.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minTx = -target.left.toFloat()
                    val maxTx = (root.width - target.right).toFloat().coerceAtLeast(minTx)
                    val minTy = -target.top.toFloat()
                    val maxTy = (root.height - target.bottom).toFloat().coerceAtLeast(minTy)
                    target.translationX = (startTx + (ev.rawX - downRawX)).coerceIn(minTx, maxTx)
                    target.translationY = (startTy + (ev.rawY - downRawY)).coerceIn(minTy, maxTy)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit()
                        .putFloat(prefBaseX + suf, target.translationX)
                        .putFloat(prefBaseY + suf, target.translationY)
                        .apply()
                    root.requestLayout()
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeEditableKeyTouchListener(
        mode: String,
        index: Int,
        getGroupViews: () -> List<TextView>,
        getCurrentValue: () -> String,
        onTap: () -> Unit
    ): View.OnTouchListener {
        var downRawX = 0f
        var downRawY = 0f
        var longPressed = false
        var cancelled = false
        var hoverTargetIdx = -1
        val dp = resources.displayMetrics.density
        val slop = 14f * dp
        val loc = IntArray(2)

        fun setHighlight(v: TextView?, active: Boolean, isTarget: Boolean = false) {
            if (v == null) return
            val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
            val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
            val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
            v.background = GradientDrawable().apply {
                setColor(
                    when {
                        active -> Color.argb(230, 120, 120, 120)
                        isTarget -> Color.argb(210, 90, 90, 90)
                        else -> Color.argb(keyAlpha, 48, 48, 48)
                    }
                )
                if (active || isTarget) {
                    setStroke((1.8f * dp).toInt(), Color.WHITE)
                }
                cornerRadius = 6f * dp
            }
        }

        var longTask: Runnable? = null

        return View.OnTouchListener { v, ev ->
            val tv = v as TextView
            val group = getGroupViews()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    longPressed = false
                    cancelled = false
                    hoverTargetIdx = -1
                    longTask = Runnable {
                        longPressed = true
                        tv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        setHighlight(tv, active = true)
                    }
                    mainHandler.postDelayed(longTask!!, 3000L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!longPressed) {
                        if (abs(ev.rawX - downRawX) > slop || abs(ev.rawY - downRawY) > slop) {
                            cancelled = true
                            longTask?.let { mainHandler.removeCallbacks(it) }
                        }
                    } else {
                        var found = -1
                        for (i in group.indices) {
                            val cand = group[i]
                            if (cand.visibility != View.VISIBLE) continue
                            cand.getLocationOnScreen(loc)
                            if (ev.rawX >= loc[0] && ev.rawX <= loc[0] + cand.width &&
                                ev.rawY >= loc[1] && ev.rawY <= loc[1] + cand.height
                            ) {
                                found = i
                                break
                            }
                        }
                        if (found != hoverTargetIdx) {
                            if (hoverTargetIdx in group.indices && hoverTargetIdx != index) {
                                setHighlight(group[hoverTargetIdx], active = false, isTarget = false)
                            }
                            hoverTargetIdx = found
                            if (hoverTargetIdx in group.indices && hoverTargetIdx != index) {
                                setHighlight(group[hoverTargetIdx], active = false, isTarget = true)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    longTask?.let { mainHandler.removeCallbacks(it) }
                    if (longPressed) {
                        setHighlight(tv, active = false)
                        if (hoverTargetIdx in group.indices && hoverTargetIdx != index) {
                            setHighlight(group[hoverTargetIdx], active = false)
                            moveKeyPosition(mode, index, hoverTargetIdx)
                        } else {
                            openActionMenuForKey(mode, index, getCurrentValue())
                        }
                    } else if (!cancelled) {
                        onTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    longTask?.let { mainHandler.removeCallbacks(it) }
                    setHighlight(tv, active = false)
                    if (hoverTargetIdx in group.indices) setHighlight(group[hoverTargetIdx], active = false)
                    true
                }
                else -> false
            }
        }
    }

    private fun moveKeyPosition(mode: String, fromIdx: Int, toIdx: Int) {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        if (mode == "full") {
            val fromVal = prefs.getString("custom_$fromIdx", customDefaults[fromIdx]) ?: customDefaults[fromIdx]
            val toVal = prefs.getString("custom_$toIdx", customDefaults[toIdx]) ?: customDefaults[toIdx]
            prefs.edit()
                .putString("custom_$fromIdx", toVal)
                .putString("custom_$toIdx", fromVal)
                .apply()
            refreshKeys()
            return
        }
        val listKey = if (mode == "left") "slim_left_list" else "slim_bottom_list"
        val def = if (mode == "left") DEFAULT_LEFT_STR else DEFAULT_BOT_STR
        val list = (prefs.getString(listKey, def) ?: def)
            .trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (fromIdx in list.indices && toIdx in list.indices) {
            val item = list.removeAt(fromIdx)
            list.add(toIdx, item)
            prefs.edit().putString(listKey, list.joinToString(" ")).apply()
            reloadAfterEdit()
        }
    }

    private fun openActionMenuForKey(mode: String, index: Int, value: String) {
        pendingEditMode = mode
        pendingEditIndex = index
        pendingEditValue = value
        actionTitleView?.text = "编辑按键：$value"
        actionPopup?.visibility = View.VISIBLE
        rootContainer?.post { rootContainer?.requestLayout() }
    }

    private fun buildActionPopup(
        root: FrameLayout,
        dp: Float,
        px: (Int) -> Int
    ) {
        val ap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(14), px(12), px(14), px(12))
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 22, 22, 24))
                cornerRadius = 10f * dp
                setStroke(px(1), Color.argb(220, 140, 140, 140))
            }
        }
        actionPopup = ap

        val tvTitle = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(10))
        }
        actionTitleView = tvTitle
        ap.addView(tvTitle)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun makeActionBtn(label: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(px(14), px(8), px(14), px(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 56, 56, 60))
                cornerRadius = 6f * dp
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = px(4)
                rightMargin = px(4)
            }
            setOnClickListener {
                ap.visibility = View.GONE
                rootContainer?.requestLayout()
                onClick()
            }
        }

        btnRow.addView(makeActionBtn("修改") {
            val i = Intent(this, EditKeyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                putExtra("mode", pendingEditMode)
                putExtra("index", pendingEditIndex)
                putExtra("current", pendingEditValue)
            }
            startActivity(i)
        })

        btnRow.addView(makeActionBtn("删除") {
            val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
            if (pendingEditMode == "full") {
                if (pendingEditIndex in customDefaults.indices) {
                    prefs.edit().putString("custom_$pendingEditIndex", "").apply()
                }
            } else {
                val listKey = if (pendingEditMode == "left") "slim_left_list" else "slim_bottom_list"
                val def = if (pendingEditMode == "left") DEFAULT_LEFT_STR else DEFAULT_BOT_STR
                val list = (prefs.getString(listKey, def) ?: def)
                    .trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
                if (pendingEditIndex in list.indices) {
                    list.removeAt(pendingEditIndex)
                    prefs.edit().putString(listKey, list.joinToString(" ")).apply()
                }
            }
            reloadAfterEdit()
        })

        btnRow.addView(makeActionBtn("取消") {})
        ap.addView(btnRow)

        root.addView(
            ap,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildNumpadPopup(
        root: FrameLayout,
        dp: Float,
        px: (Int) -> Int
    ) {
        val np = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(5), px(6), px(6))
            visibility = View.GONE
        }
        numpadPopup = np

        val npHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                px(18)
            ).apply { bottomMargin = px(2) }
        }
        val npSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        npHeader.addView(npSpacer)

        val npClose = TextView(this).apply {
            text = "✕"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#BBBBBB"))
            setPadding(px(8), 0, px(2), 0)
            setOnClickListener { setNumpadPopupOpen(false) }
        }
        npHeader.addView(npClose)
        np.addView(npHeader)

        val npDrag = makeUniversalDragListener(root, np, "num_tx", "num_ty")
        np.setOnTouchListener(npDrag)
        npHeader.setOnTouchListener(npDrag)
        npSpacer.setOnTouchListener(npDrag)

        numpadKeyViews.clear()
        val numRows = listOf(
            listOf("7" to { sendChar('7') }, "8" to { sendChar('8') }, "9" to { sendChar('9') }),
            listOf("4" to { sendChar('4') }, "5" to { sendChar('5') }, "6" to { sendChar('6') }),
            listOf("1" to { sendChar('1') }, "2" to { sendChar('2') }, "3" to { sendChar('3') }),
            listOf(
                "0" to { sendChar('0') },
                "⌫" to { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) },
                "↵" to { sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) }
            )
        )

        for (r in numRows) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = px(3) }
            }
            for ((label, action) in r) {
                val isFunc = (label == "⌫" || label == "↵")
                val tv = TextView(this).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = 14f
                    setTextColor(Color.parseColor("#EDEDED"))
                    layoutParams = LinearLayout.LayoutParams(px(42), px(34)).apply {
                        leftMargin = px(2)
                        rightMargin = px(2)
                    }
                    setOnClickListener { action() }
                }
                numpadKeyViews.add(tv to isFunc)
                rowLayout.addView(tv)
            }
            np.addView(rowLayout)
        }

        val npParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        ).apply {
            leftMargin = px(68)
            bottomMargin = px(70)
        }
        root.addView(np, npParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildFullPanel(
        root: FrameLayout,
        dp: Float,
        px: (Int) -> Int
    ) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(6), px(8), px(8))
        }
        floatingPanel = panel

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                px(24)
            ).apply { bottomMargin = px(4) }
        }

        val switchBtn = CycleArrowView(this, 1.5f).apply {
            layoutParams = LinearLayout.LayoutParams(px(22), px(22)).apply {
                leftMargin = px(2)
                rightMargin = px(8)
            }
            setOnClickListener { openImePickerWithBall() }
        }
        header.addView(switchBtn)

        val btnSlimMode = ModeCircleView(this, filled = false).apply {
            layoutParams = LinearLayout.LayoutParams(px(22), px(22))
            setOnClickListener { toggleSlimMode(true) }
        }
        header.addView(btnSlimMode)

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
            setOnClickListener { collapseToBall() }
        }
        header.addView(btnHide)
        panel.addView(header)

        val dragListener = makeUniversalDragListener(root, panel, "pos_tx", "pos_ty")
        panel.setOnTouchListener(dragListener)
        header.setOnTouchListener(dragListener)
        dragSpacer.setOnTouchListener(dragListener)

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
            }
            tv.setOnTouchListener(
                makeEditableKeyTouchListener(
                    mode = "full",
                    index = i,
                    getGroupViews = { customKeyViews },
                    getCurrentValue = {
                        val p = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                        p.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
                    },
                    onTap = {
                        val p = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                        val raw = p.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
                        runCustomAction(raw)
                    }
                )
            )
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
    }

    private fun readKeyList(prefs: android.content.SharedPreferences, listKey: String, fallback: String): List<String> {
        val raw = prefs.getString(listKey, fallback) ?: fallback
        return raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun rebuildSlimBars() {
        val root = rootContainer ?: return
        val lb = leftBar ?: return
        val bb = bottomBar ?: return
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val scalePct = prefs.getInt("scale_pct", 100).coerceIn(70, 130)
        val scaleF = scalePct / 100f
        val dm = resources.displayMetrics
        val dp = dm.density
        fun px(v: Int) = (v * dp).toInt()
        fun spx(v: Int) = (v * dp * scaleF).toInt().coerceAtLeast(1)

        val bgAlpha = (alphaPct * 255 / 100).coerceIn(30, 245)
        val keyAlpha = (bgAlpha + 25).coerceIn(45, 235)
        fun keyBg() = GradientDrawable().apply {
            setColor(Color.argb(keyAlpha, 48, 48, 48))
            cornerRadius = 6f * dp
        }

        val tp = TextPaint().apply { textSize = 12f * dp * scaleF }
        fun smartTextSize(label: String): Float = when {
            label.length >= 6 -> 9f * scaleF
            label.length >= 3 -> 10.5f * scaleF
            else -> 12f * scaleF
        }

        // 1. 左侧栏
        lb.removeAllViews()
        slimLeftBtnViews.clear()
        val leftKeys = readKeyList(prefs, "slim_left_list", DEFAULT_LEFT_STR)
        val maxColHeight = (dm.heightPixels * 0.84f).toInt()
        val leftKeyW = spx(44)
        val leftKeyH = spx(30)
        val leftTopMargin = px(3)
        val leftColGap = px(4)
        val leftHeaderH = px(18) + px(2)

        val leftDragListener = makeUniversalDragListener(root, lb, "left_tx", "left_ty")
        lb.setOnTouchListener(leftDragListener)

        val leftCols = mutableListOf<MutableList<Pair<Int, String>>>()
        var curCol = mutableListOf<Pair<Int, String>>()
        var curH = leftHeaderH + px(12)
        for ((idx, k) in leftKeys.withIndex()) {
            val need = leftKeyH + leftTopMargin
            if (curCol.isNotEmpty() && curH + need > maxColHeight) {
                leftCols.add(curCol)
                curCol = mutableListOf(idx to k)
                curH = px(12) + need
            } else {
                curCol.add(idx to k)
                curH += need
            }
        }
        leftCols.add(curCol)

        for ((colIdx, colItems) in leftCols.withIndex()) {
            val colLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (colIdx > 0) leftMargin = leftColGap
                }
            }
            colLayout.setOnTouchListener(leftDragListener)

            if (colIdx == 0) {
                val btnToFull = ModeCircleView(this, filled = true).apply {
                    layoutParams = LinearLayout.LayoutParams(px(20), px(18)).apply {
                        bottomMargin = px(2)
                    }
                    setOnClickListener { toggleSlimMode(false) }
                }
                colLayout.addView(btnToFull)
            }

            for ((keyIdx, k) in colItems) {
                val tv = TextView(this).apply {
                    text = k
                    gravity = Gravity.CENTER
                    textSize = smartTextSize(k)
                    setTextColor(Color.parseColor("#EDEDED"))
                    isSingleLine = true
                    background = keyBg()
                    layoutParams = LinearLayout.LayoutParams(leftKeyW, leftKeyH).apply {
                        topMargin = leftTopMargin
                    }
                }
                tv.setOnTouchListener(
                    makeEditableKeyTouchListener(
                        mode = "left",
                        index = keyIdx,
                        getGroupViews = { slimLeftBtnViews },
                        getCurrentValue = { k },
                        onTap = { runCustomAction(k) }
                    )
                )
                slimLeftBtnViews.add(tv)
                colLayout.addView(tv)
            }
            lb.addView(colLayout)
        }

        // 2. 底部栏
        bb.removeAllViews()
        slimBotBtnViews.clear()
        btnSlimNumToggle = null
        val botKeys = readKeyList(prefs, "slim_bottom_list", DEFAULT_BOT_STR)
        val maxRowWidth = (dm.widthPixels - px(28)).coerceAtLeast(px(200))
        val botKeyMinW = spx(34)
        val botKeyH = spx(34)
        val botSideMargin = px(2)
        val numBtnW = spx(36)
        val botControlsW = px(6) + px(22) + px(6) + numBtnW + px(6) + px(28) + px(14)

        fun calcKeyWidth(label: String): Int {
            val textW = tp.measureText(label).toInt() + spx(12)
            return textW.coerceAtLeast(botKeyMinW)
        }

        val botRows = mutableListOf<MutableList<Pair<Int, String>>>()
        var curRow = mutableListOf<Pair<Int, String>>()
        var curW = botControlsW
        for ((idx, k) in botKeys.withIndex()) {
            val need = calcKeyWidth(k) + botSideMargin * 2
            if (curRow.isNotEmpty() && curW + need > maxRowWidth) {
                botRows.add(curRow)
                curRow = mutableListOf(idx to k)
                curW = px(14) + need
            } else {
                curRow.add(idx to k)
                curW += need
            }
        }
        botRows.add(curRow)

        val bottomDragListener = makeUniversalDragListener(root, bb, "bot_tx", "bot_ty")
        bb.setOnTouchListener(bottomDragListener)

        val tempBotViews = MutableList<TextView?>(botKeys.size) { null }

        for (rowIdx in botRows.indices.reversed()) {
            val rowItems = botRows[rowIdx]
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx < botRows.lastIndex) topMargin = px(4)
                }
            }
            rowLayout.setOnTouchListener(bottomDragListener)

            if (rowIdx == 0) {
                val bSwitch = CycleArrowView(this, 1.5f).apply {
                    layoutParams = LinearLayout.LayoutParams(px(22), px(22)).apply {
                        leftMargin = px(2)
                        rightMargin = px(6)
                    }
                    setOnClickListener { openImePickerWithBall() }
                }
                rowLayout.addView(bSwitch)

                val bNum = TextView(this).apply {
                    text = "123"
                    gravity = Gravity.CENTER
                    textSize = 10.5f * scaleF
                    setTextColor(Color.parseColor("#EDEDED"))
                    isSingleLine = true
                    layoutParams = LinearLayout.LayoutParams(numBtnW, botKeyH).apply {
                        rightMargin = px(4)
                    }
                    setOnClickListener { setNumpadPopupOpen(!numpadPopupOpen) }
                }
                btnSlimNumToggle = bNum
                rowLayout.addView(bNum)
            }

            for ((keyIdx, k) in rowItems) {
                val kw = calcKeyWidth(k)
                val tv = TextView(this).apply {
                    text = k
                    gravity = Gravity.CENTER
                    textSize = smartTextSize(k)
                    setTextColor(Color.parseColor("#EDEDED"))
                    isSingleLine = true
                    background = keyBg()
                    layoutParams = LinearLayout.LayoutParams(kw, botKeyH).apply {
                        leftMargin = botSideMargin
                        rightMargin = botSideMargin
                    }
                }
                tv.setOnTouchListener(
                    makeEditableKeyTouchListener(
                        mode = "bottom",
                        index = keyIdx,
                        getGroupViews = { slimBotBtnViews },
                        getCurrentValue = { k },
                        onTap = { runCustomAction(k) }
                    )
                )
                tempBotViews[keyIdx] = tv
                rowLayout.addView(tv)
            }

            if (rowIdx == 0) {
                val bHide = TextView(this).apply {
                    text = "✕"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#BBBBBB"))
                    setPadding(px(10), 0, px(4), 0)
                    setOnClickListener { collapseToBall() }
                }
                rowLayout.addView(bHide)
            }
            bb.addView(rowLayout)
        }

        for (v in tempBotViews) {
            if (v != null) slimBotBtnViews.add(v)
        }
    }

    private fun setNumpadPopupOpen(open: Boolean) {
        numpadPopupOpen = open
        applyAppearance()
        refreshKeys()
    }

    private fun toggleSlimMode(enable: Boolean) {
        cddaSlimMode = enable
        if (!enable) numpadPopupOpen = false
        getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("cdda_slim_mode", enable).apply()
        if (enable) rebuildSlimBars()
        applyAppearance()
        refreshKeys()
    }

    private fun openImePickerWithBall() {
        if (Settings.canDrawOverlays(this)) {
            getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("ball_mode", true).apply()
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_SHOW_BALL)
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    private fun collapseToBall() {
        numpadPopupOpen = false
        actionPopup?.visibility = View.GONE
        if (Settings.canDrawOverlays(this)) {
            getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("ball_mode", true).apply()
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_SHOW_BALL)
        }
        requestHideSelf(0)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        cddaSlimMode = prefs.getBoolean("cdda_slim_mode", false)
        rebuildSlimBars()
        applyAppearance()
        refreshKeys()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (FloatingSwitcherService.isServiceRunning) {
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_HIDE_BALL)
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        numpadPopupOpen = false
        numpadPopup?.visibility = View.GONE
        actionPopup?.visibility = View.GONE
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        if (Settings.canDrawOverlays(this) && prefs.getBoolean("ball_mode", false)) {
            FloatingSwitcherService.sendAction(this, FloatingSwitcherService.ACTION_SHOW_BALL)
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val root = rootContainer ?: return
        val h = root.height
        if (h <= 0) return

        outInsets.contentTopInsets = h
        outInsets.visibleTopInsets = h
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()

        val loc = IntArray(2)
        if (!cddaSlimMode) {
            val panel = floatingPanel ?: return
            if (panel.visibility == View.VISIBLE && panel.width > 0) {
                panel.getLocationInWindow(loc)
                outInsets.touchableRegion.set(
                    loc[0], loc[1], loc[0] + panel.width, loc[1] + panel.height
                )
            }
        } else {
            val lb = leftBar
            val bb = bottomBar
            if (lb != null && lb.visibility == View.VISIBLE && lb.width > 0) {
                lb.getLocationInWindow(loc)
                outInsets.touchableRegion.op(
                    loc[0], loc[1], loc[0] + lb.width, loc[1] + lb.height,
                    Region.Op.UNION
                )
            }
            if (bb != null && bb.visibility == View.VISIBLE && bb.width > 0) {
                bb.getLocationInWindow(loc)
                outInsets.touchableRegion.op(
                    loc[0], loc[1], loc[0] + bb.width, loc[1] + bb.height,
                    Region.Op.UNION
                )
            }
        }

        for (pop in listOfNotNull(numpadPopup, actionPopup)) {
            if (pop.visibility == View.VISIBLE && pop.width > 0) {
                pop.getLocationInWindow(loc)
                outInsets.touchableRegion.op(
                    loc[0], loc[1], loc[0] + pop.width, loc[1] + pop.height,
                    Region.Op.UNION
                )
            }
        }
    }

    private fun toggleRightNumpad() {
        rightNumpadMode = !rightNumpadMode
        refreshKeys()
    }

    private fun applyAppearance() {
        val panel = floatingPanel ?: return
        val lb = leftBar ?: return
        val bb = bottomBar ?: return
        val np = numpadPopup ?: return
        val root = rootContainer ?: return
        val spacer = heightSpacer ?: return
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val scalePct = prefs.getInt("scale_pct", 100).coerceIn(70, 130)
        val scaleF = scalePct / 100f
        val dm = resources.displayMetrics
        val dp = dm.density

        val spLp = spacer.layoutParams
        val targetH = (dm.heightPixels * 0.92f).toInt()
        if (spLp.height != targetH) {
            spLp.height = targetH
            spacer.layoutParams = spLp
        }

        val bgAlpha = (alphaPct * 255 / 100).coerceIn(30, 245)
        fun makePanelBg() = GradientDrawable().apply {
            setColor(Color.argb(bgAlpha, 16, 16, 16))
            cornerRadius = 10f * dp
            setStroke((1 * dp).toInt(), Color.argb((bgAlpha + 40).coerceAtMost(255), 95, 95, 95))
        }

        panel.background = makePanelBg()
        lb.background = makePanelBg()
        bb.background = makePanelBg()
        np.background = makePanelBg()

        val baseWidth = (580 * dp * scaleF).toInt()
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        lp.width = baseWidth.coerceAtMost(dm.widthPixels - (16 * dp).toInt())
        panel.layoutParams = lp

        for ((tv, _) in numpadKeyViews) {
            val nlp = tv.layoutParams
            nlp.width = (42 * dp * scaleF).toInt().coerceAtLeast(1)
            nlp.height = (34 * dp * scaleF).toInt().coerceAtLeast(1)
            tv.layoutParams = nlp
            tv.textSize = 14f * scaleF
        }

        panel.visibility = if (cddaSlimMode) View.GONE else View.VISIBLE
        lb.visibility = if (cddaSlimMode) View.VISIBLE else View.GONE
        bb.visibility = if (cddaSlimMode) View.VISIBLE else View.GONE
        np.visibility = if (numpadPopupOpen) View.VISIBLE else View.GONE

        val suf = orientSuffix()
        root.post {
            fun clampView(v: View, bx: String, by: String) {
                if (v.visibility != View.VISIBLE || v.width <= 0) return
                val minTx = -v.left.toFloat()
                val maxTx = (root.width - v.right).toFloat().coerceAtLeast(minTx)
                val minTy = -v.top.toFloat()
                val maxTy = (root.height - v.bottom).toFloat().coerceAtLeast(minTy)
                v.translationX = prefs.getFloat(bx + suf, 0f).coerceIn(minTx, maxTx)
                v.translationY = prefs.getFloat(by + suf, 0f).coerceIn(minTy, maxTy)
            }
            clampView(panel, "pos_tx", "pos_ty")
            clampView(lb, "left_tx", "left_ty")
            clampView(bb, "bot_tx", "bot_ty")
            clampView(np, "num_tx", "num_ty")
            root.requestLayout()
        }
    }

    private fun refreshKeys() {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
        val dp = resources.displayMetrics.density

        fun keyBg() = GradientDrawable().apply {
            setColor(Color.argb(keyAlpha, 48, 48, 48))
            cornerRadius = 6f * dp
        }

        btnSlimNumToggle?.background = GradientDrawable().apply {
            setColor(
                if (numpadPopupOpen) Color.argb(keyAlpha, 105, 105, 105)
                else Color.argb(keyAlpha, 34, 34, 34)
            )
            if (numpadPopupOpen) {
                setStroke((1 * dp).toInt(), Color.argb(keyAlpha, 185, 185, 185))
            }
            cornerRadius = 6f * dp
        }

        for ((tv, isFunc) in numpadKeyViews) {
            tv.background = GradientDrawable().apply {
                setColor(if (isFunc) Color.argb(keyAlpha, 34, 34, 34) else Color.argb(keyAlpha, 58, 58, 58))
                cornerRadius = 6f * dp
            }
        }

        for ((i, tv) in customKeyViews.withIndex()) {
            val raw = prefs.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
            tv.text = raw.ifBlank { "空" }
            tv.background = keyBg()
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

        rootContainer?.post { rootContainer?.requestLayout() }
    }

    private fun runCustomAction(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return

        // 检查是否命中自定义宏
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val macroObj = try {
            JSONObject(prefs.getString("macros_json", "{}") ?: "{}")
        } catch (_: Exception) {
            null
        }
        if (macroObj != null && macroObj.has(trimmed)) {
            val seqStr = macroObj.optString(trimmed, "").trim()
            val steps = seqStr.split(Regex("\\s+")).filter { it.isNotEmpty() }
            for ((idx, step) in steps.withIndex()) {
                if (idx == 0) {
                    executeSingleKey(step)
                } else {
                    mainHandler.postDelayed({ executeSingleKey(step) }, idx * 45L)
                }
            }
            return
        }

        executeSingleKey(trimmed)
    }

    private fun executeSingleKey(token: String) {
        when (token.lowercase()) {
            "123", "数字" -> setNumpadPopupOpen(!numpadPopupOpen)
            "esc", "escape" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
            "tab" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
            "backtab", "shift+tab", "btab" -> sendShiftTab()
            "space", "空格" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_SPACE)
            "enter", "回车" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            "del", "backspace", "退格" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            "pgup" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP)
            "pgdn" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN)
            "up", "↑" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            "down", "↓" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            "left", "←" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            "right", "→" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            else -> {
                for (ch in token) {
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
