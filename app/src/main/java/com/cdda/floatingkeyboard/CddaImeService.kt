package com.cdda.floatingkeyboard

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
import android.widget.Toast

class CddaImeService : InputMethodService() {

    private var rootContainer: FrameLayout? = null
    private var heightSpacer: View? = null
    private var floatingPanel: LinearLayout? = null
    private var dragCircle: View? = null
    private var btnVoice: TextView? = null

    private var shiftOn = false
    private var numMode = false
    private var rightNumpadMode = false
    private var isListening = false
    private var speechRecognizer: SpeechRecognizer? = null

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

        // 隐形撑高条：解决系统强制 WRAP_CONTENT 导致无法上下大范围拖动的问题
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

        // 极简顶部栏：深色圆点拖动 + 中间可拖空白 + 语音 + 切输入法 + 收起
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                px(22)
            ).apply { bottomMargin = px(4) }
        }

        val circle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(px(14), px(14)).apply {
                leftMargin = px(2)
            }
        }
        dragCircle = circle
        header.addView(circle)

        val dragSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        header.addView(dragSpacer)

        val voiceBtn = TextView(this).apply {
            text = "🎤"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(px(8), 0, px(8), 0)
            setOnClickListener { toggleVoiceInput() }
        }
        btnVoice = voiceBtn
        header.addView(voiceBtn)

        val switchBtn = TextView(this).apply {
            text = "🌐"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(px(8), 0, px(8), 0)
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }
        header.addView(switchBtn)

        val btnHide = TextView(this).apply {
            text = "✕"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CCCCCC"))
            setPadding(px(8), 0, px(4), 0)
            setOnClickListener {
                stopVoiceInput()
                requestHideSelf(0)
            }
        }
        header.addView(btnHide)
        panel.addView(header)

        // 全屏范围拖动逻辑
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

        // 最上方一排：8 个自定义按键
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
                setTextColor(Color.parseColor("#E6F2FF"))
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

        // 主体区域：左侧正常键盘 + 空隙 + 右侧小键盘/方向键区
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
                specialKey("Tab", KeyEvent.KEYCODE_TAB, 1.35f, isFunc = true),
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
                    setTextColor(Color.WHITE)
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
                    setTextColor(Color.WHITE)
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

    override fun onDestroy() {
        stopVoiceInput()
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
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

    private fun toggleVoiceInput() {
        if (isListening) {
            stopVoiceInput()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "请先打开【CDDA悬浮键盘】点第3项授权麦克风", Toast.LENGTH_SHORT).show()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "系统无内置语音引擎，可点 🌐 切到微信语音", Toast.LENGTH_SHORT).show()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
            return
        }

        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        btnVoice?.text = "🔴"
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        isListening = false
                        btnVoice?.text = "🎤"
                    }
                    override fun onError(error: Int) {
                        isListening = false
                        btnVoice?.text = "🎤"
                        Toast.makeText(this@CddaImeService, "未识别到语音($error)，可点 🌐 切微信语音", Toast.LENGTH_SHORT).show()
                    }
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        btnVoice?.text = "🎤"
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()
                        if (!text.isNullOrEmpty()) {
                            currentInputConnection?.commitText(text, 1)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            isListening = true
            btnVoice?.text = "🔴"
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            btnVoice?.text = "🎤"
            Toast.makeText(this, "语音启动失败，可点 🌐 切输入法", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopVoiceInput() {
        if (isListening) {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {}
        }
        isListening = false
        btnVoice?.text = "🎤"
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
            setColor(Color.argb(bgAlpha, 18, 19, 24))
            cornerRadius = 10f * dp
            setStroke((1 * dp).toInt(), Color.argb((bgAlpha + 40).coerceAtMost(255), 110, 115, 135))
        }

        dragCircle?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb((bgAlpha + 85).coerceAtMost(255), 40, 44, 56))
            setStroke((1.5f * dp).toInt(), Color.argb((bgAlpha + 70).coerceAtMost(255), 150, 160, 185))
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
                setColor(Color.argb(keyAlpha, 44, 62, 82))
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
                        activeHighlight -> Color.argb(keyAlpha, 55, 115, 195)
                        kd.isFunc -> Color.argb(keyAlpha, 38, 41, 49)
                        else -> Color.argb(keyAlpha, 62, 65, 76)
                    }
                )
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
                            highlightToggle -> Color.argb(keyAlpha, 55, 115, 195)
                            rk.isFunc -> Color.argb(keyAlpha, 38, 41, 49)
                            else -> Color.argb(keyAlpha, 62, 65, 76)
                        }
                    )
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
