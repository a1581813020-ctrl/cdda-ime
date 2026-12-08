package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class CddaImeService : InputMethodService() {

    private var rootContainer: FrameLayout? = null
    private var floatingPanel: LinearLayout? = null
    private var shiftOn = false
    private var numMode = false
    private val keyViews = mutableListOf<Pair<TextView, KeyDef>>()
    private val kcm by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    private data class KeyDef(
        val normalLabel: String,
        val shiftLabel: String = normalLabel,
        val numLabel: String = normalLabel,
        val normalAction: () -> Unit,
        val shiftAction: () -> Unit = normalAction,
        val numAction: () -> Unit = normalAction,
        val weight: Float = 1f,
        val isModifier: Boolean = false
    )

    override fun onEvaluateFullscreenMode(): Boolean = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateInputView(): View {
        val dm = resources.displayMetrics
        val dp = dm.density
        fun px(v: Int) = (v * dp).toInt()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * 0.92f).toInt()
            )
        }
        rootContainer = root

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(4), px(6), px(6))
        }
        floatingPanel = panel

        // 顶部拖动栏
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), px(2), px(4), px(4))
        }

        val dragTitle = TextView(this).apply {
            text = "⠿ 按住拖动 CDDA键盘"
            textSize = 11f
            setTextColor(Color.parseColor("#DDDDDD"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(dragTitle)

        val btnHide = TextView(this).apply {
            text = " 收起 ✕ "
            textSize = 11f
            setTextColor(Color.parseColor("#FFAAAA"))
            setPadding(px(6), px(2), px(6), px(2))
            setOnClickListener { requestHideSelf(0) }
        }
        header.addView(btnHide)
        panel.addView(header)

        // 按住顶部栏拖动位置
        var downRawX = 0f
        var downRawY = 0f
        var startTx = 0f
        var startTy = 0f
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)

        dragTitle.setOnTouchListener { _, ev ->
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

        // 构建 4 行按键
        keyViews.clear()
        val rows = listOf(
            listOf(
                specialKey("Esc", KeyEvent.KEYCODE_ESCAPE, 1.2f),
                specialKey("Tab", KeyEvent.KEYCODE_TAB, 1.2f),
                modeKey("123"),
                charKey('/', '?', '1'),
                charKey('\\', '|', '2'),
                charKey('&', '$', '3'),
                charKey('*', '!', '4'),
                charKey('@', '"', '5'),
                charKey('(', ')', '6'),
                charKey('<', ',', '7'),
                charKey('>', '.', '8'),
                specialKey("⌫", KeyEvent.KEYCODE_DEL, 1.2f)
            ),
            listOf(
                letterKey('q', '9'), letterKey('w', '0'), letterKey('e', '-'),
                letterKey('r', '='), letterKey('t', ';'), letterKey('y', ':'),
                letterKey('u', '['), letterKey('i', ']'), letterKey('o', '\''),
                letterKey('p', '"'),
                specialKey("↑", KeyEvent.KEYCODE_DPAD_UP)
            ),
            listOf(
                letterKey('a', '!'), letterKey('s', '?'), letterKey('d', '$'),
                letterKey('f', '|'), letterKey('g', '+'), letterKey('h', '_'),
                letterKey('j', '#'), letterKey('k', '%'), letterKey('l', '~'),
                specialKey("←", KeyEvent.KEYCODE_DPAD_LEFT),
                specialKey("→", KeyEvent.KEYCODE_DPAD_RIGHT)
            ),
            listOf(
                shiftKey(),
                letterKey('z', '`'), letterKey('x', '^'), letterKey('c', '{'),
                letterKey('v', '}'), letterKey('b', ','), letterKey('n', '.'),
                letterKey('m', '/'),
                specialKey("␣", KeyEvent.KEYCODE_SPACE, 1.4f),
                specialKey("↓", KeyEvent.KEYCODE_DPAD_DOWN),
                specialKey("↵", KeyEvent.KEYCODE_ENTER, 1.3f)
            )
        )

        for (row in rows) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = px(3) }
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
                keyViews.add(tv to kd)
                rowLayout.addView(tv)
            }
            panel.addView(rowLayout)
        }

        val panelParams = FrameLayout.LayoutParams(
            px(460),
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

    private fun applyAppearance() {
        val panel = floatingPanel ?: return
        val root = rootContainer ?: return
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val scalePct = prefs.getInt("scale_pct", 100).coerceIn(70, 130)
        val dp = resources.displayMetrics.density

        val bgAlpha = (alphaPct * 255 / 100).coerceIn(30, 245)
        panel.background = GradientDrawable().apply {
            setColor(Color.argb(bgAlpha, 20, 20, 24))
            cornerRadius = 10f * dp
            setStroke((1 * dp).toInt(), Color.argb((bgAlpha + 40).coerceAtMost(255), 110, 110, 130))
        }

        val baseWidth = (460 * dp * scalePct / 100f).toInt()
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        lp.width = baseWidth.coerceAtMost(resources.displayMetrics.widthPixels - (16 * dp).toInt())
        panel.layoutParams = lp

        panel.translationX = prefs.getFloat("pos_tx", 0f)
        panel.translationY = prefs.getFloat("pos_ty", 0f)
        root.requestLayout()
    }

    private fun refreshKeys() {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
        val dp = resources.displayMetrics.density

        for ((tv, kd) in keyViews) {
            tv.text = when {
                numMode -> kd.numLabel
                shiftOn -> kd.shiftLabel
                else -> kd.normalLabel
            }
            val activeHighlight = (kd.normalLabel == "Shift" && shiftOn) || (kd.normalLabel == "123" && numMode)
            tv.background = GradientDrawable().apply {
                setColor(
                    if (activeHighlight) Color.argb(keyAlpha, 55, 115, 195)
                    else Color.argb(keyAlpha, 52, 54, 62)
                )
                cornerRadius = 6f * dp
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

    private fun specialKey(label: String, keyCode: Int, weight: Float = 1f): KeyDef {
        return KeyDef(
            normalLabel = label,
            normalAction = { sendDownUpKeyEvents(keyCode) },
            weight = weight
        )
    }

    private fun shiftKey() = KeyDef(
        normalLabel = "Shift",
        normalAction = {
            shiftOn = !shiftOn
            if (shiftOn) numMode = false
            refreshKeys()
        },
        weight = 1.3f,
        isModifier = true
    )

    private fun modeKey(label: String) = KeyDef(
        normalLabel = label,
        normalAction = {
            numMode = !numMode
            if (numMode) shiftOn = false
            refreshKeys()
        },
        weight = 1.1f,
        isModifier = true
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
