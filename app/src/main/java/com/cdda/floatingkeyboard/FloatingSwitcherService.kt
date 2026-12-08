package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import kotlin.math.abs

class FloatingSwitcherService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayRoot: FrameLayout? = null
    private var floatingPanel: LinearLayout? = null
    private var miniBall: View? = null
    private var wmParams: WindowManager.LayoutParams? = null
    private var isMinimized = false

    private var shiftOn = false
    private var numMode = false
    private var rightNumpadMode = false

    private val mainKeyViews = mutableListOf<Pair<TextView, KeyDef>>()
    private val rightKeyViews = mutableListOf<Pair<TextView, RightKeyDef>>()
    private val customKeyViews = mutableListOf<TextView>()
    private val customDefaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
    private val kcm by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var keyInjector: IKeyInjector? = null
    private var isBinding = false

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, KeyInjectorUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("injector")
            .debuggable(false)
            .version(1)
    }

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            isBinding = false
            keyInjector = if (service != null && service.pingBinder()) {
                IKeyInjector.Stub.asInterface(service)
            } else {
                null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBinding = false
            keyInjector = null
        }
    }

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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotice()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        bindShizukuService()
        showKeyboardOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (keyInjector == null) bindShizukuService()
        return START_STICKY
    }

    private fun startForegroundNotice() {
        val channelId = "cdda_shizuku_keyboard"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(channelId, "CDDA Shizuku 悬浮键盘", NotificationManager.IMPORTANCE_MIN)
            nm.createNotificationChannel(ch)
            val n = Notification.Builder(this, channelId)
                .setContentTitle("CDDA悬浮键盘运行中")
                .setContentText("正在通过 Shizuku 发送按键（游戏底栏常驻）")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .build()
            startForeground(1002, n)
        }
    }

    private fun bindShizukuService() {
        if (isBinding) return
        try {
            if (!Shizuku.pingBinder()) return
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return
            isBinding = true
            Shizuku.bindUserService(userServiceArgs, serviceConn)
        } catch (_: Throwable) {
            isBinding = false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showKeyboardOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val scalePct = prefs.getInt("scale_pct", 100).coerceIn(70, 130)
        val dm = resources.displayMetrics
        val dp = dm.density
        fun px(v: Int) = (v * dp).toInt()

        val bgAlpha = (alphaPct * 255 / 100).coerceIn(30, 245)
        val keyAlpha = (bgAlpha + 25).coerceIn(45, 235)
        val baseWidth = (580 * dp * scalePct / 100f).toInt()
            .coerceAtMost(dm.widthPixels - px(16))

        val overlayType = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            baseWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("win_x", px(20))
            y = prefs.getInt("win_y", (dm.heightPixels * 0.45f).toInt())
        }
        wmParams = lp

        val root = FrameLayout(this)
        overlayRoot = root

        // 1. 完整悬浮键盘面板
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(5), px(8), px(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(bgAlpha, 16, 16, 16))
                cornerRadius = 10f * dp
                setStroke(px(1), Color.argb((bgAlpha + 40).coerceAtMost(255), 95, 95, 95))
            }
        }
        floatingPanel = panel

        // 顶部栏：[深色拖动圆点] [间距] [双箭头循环切系统输入法] ---- [空白可拖区] ---- [✕ 缩成小球]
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
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb((bgAlpha + 85).coerceAtMost(255), 35, 35, 35))
                setStroke((1.5f * dp).toInt(), Color.argb((bgAlpha + 70).coerceAtMost(255), 130, 130, 130))
            }
        }
        header.addView(circle)

        val switchBtn = CycleArrowView(this, 1.5f).apply {
            layoutParams = LinearLayout.LayoutParams(px(22), px(22))
            setOnClickListener {
                val i = Intent(this@FloatingSwitcherService, PickerActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                }
                startActivity(i)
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
            setOnClickListener { setMinimizedMode(true, baseWidth) }
        }
        header.addView(btnHide)
        panel.addView(header)

        // 全屏任意方向自由拖动
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0

        val dragTouchListener = View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = lp.x
                    startY = lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (ev.rawX - downX).toInt()
                    lp.y = startY + (ev.rawY - downY).toInt()
                    try { wm.updateViewLayout(root, lp) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("win_x", lp.x).putInt("win_y", lp.y).apply()
                    true
                }
                else -> false
            }
        }
        circle.setOnTouchListener(dragTouchListener)
        dragSpacer.setOnTouchListener(dragTouchListener)

        // 顶部 8 个自定义按键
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
                    val raw = prefs.getString("custom_$i", customDefaults[i]) ?: customDefaults[i]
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
                KeyDef("Tab", "BTab", "Tab", { sendKeyCode(KeyEvent.KEYCODE_TAB) }, { sendShiftTab() }, weight = 1.35f, isFunc = true),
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
                                refreshKeys(keyAlpha)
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
                RightKeyDef("PgUp", "7", { sendKeyCode(KeyEvent.KEYCODE_PAGE_UP) }, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_7) }, isFunc = true),
                RightKeyDef("PgDn", "8", { sendKeyCode(KeyEvent.KEYCODE_PAGE_DOWN) }, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_8) }, isFunc = true),
                RightKeyDef("1-9", "9", { toggleRightNumpad(keyAlpha) }, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_9) }, isToggle = true, isFunc = true)
            ),
            listOf(
                RightKeyDef("", "4", null, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_4) }),
                RightKeyDef("", "5", null, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_5) }),
                RightKeyDef("", "6", null, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_6) })
            ),
            listOf(
                RightKeyDef("", "1", null, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_1) }),
                RightKeyDef("↑", "2", { sendKeyCode(KeyEvent.KEYCODE_DPAD_UP) }, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_2) }, isFunc = true),
                RightKeyDef("", "3", null, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_3) })
            ),
            listOf(
                RightKeyDef("←", "0", { sendKeyCode(KeyEvent.KEYCODE_DPAD_LEFT) }, { sendKeyCode(KeyEvent.KEYCODE_NUMPAD_0) }, isFunc = true),
                RightKeyDef("↓", ".", { sendKeyCode(KeyEvent.KEYCODE_DPAD_DOWN) }, { sendChar('.') }, isFunc = true),
                RightKeyDef("→", "方向", { sendKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT) }, { toggleRightNumpad(keyAlpha) }, isToggle = true, isFunc = true)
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

        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 2. 最小化小圆球（点一下展开键盘，拖动移位置，长按彻底关闭）
        val ballSize = px(38)
        val ball = TextView(this).apply {
            text = "⌨"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#D4D4D4"))
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(165, 22, 22, 22))
                setStroke((1.5f * dp).toInt(), Color.argb(180, 125, 125, 125))
            }
        }
        miniBall = ball

        var bDownX = 0f
        var bDownY = 0f
        var bStartX = 0
        var bStartY = 0
        var bMoved = false
        var bLongPressed = false

        val longPressClose = Runnable {
            bLongPressed = true
            Toast.makeText(this, "CDDA悬浮键盘已关闭", Toast.LENGTH_SHORT).show()
            stopSelf()
        }

        ball.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bDownX = ev.rawX
                    bDownY = ev.rawY
                    bStartX = lp.x
                    bStartY = lp.y
                    bMoved = false
                    bLongPressed = false
                    handler.postDelayed(longPressClose, 650)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - bDownX
                    val dy = ev.rawY - bDownY
                    if (abs(dx) > 8 || abs(dy) > 8) {
                        bMoved = true
                        handler.removeCallbacks(longPressClose)
                    }
                    if (bMoved) {
                        lp.x = bStartX + dx.toInt()
                        lp.y = bStartY + dy.toInt()
                        try { wm.updateViewLayout(root, lp) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressClose)
                    if (bMoved) {
                        prefs.edit().putInt("ball_x", lp.x).putInt("ball_y", lp.y).apply()
                    } else if (!bLongPressed && ev.actionMasked == MotionEvent.ACTION_UP) {
                        setMinimizedMode(false, baseWidth)
                    }
                    true
                }
                else -> false
            }
        }

        root.addView(ball, FrameLayout.LayoutParams(ballSize, ballSize))
        refreshKeys(keyAlpha)
        wm.addView(root, lp)
    }

    private fun setMinimizedMode(minimize: Boolean, baseWidth: Int) {
        val wm = windowManager ?: return
        val root = overlayRoot ?: return
        val panel = floatingPanel ?: return
        val ball = miniBall ?: return
        val lp = wmParams ?: return
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val dp = resources.displayMetrics.density

        isMinimized = minimize
        if (minimize) {
            panel.visibility = View.GONE
            ball.visibility = View.VISIBLE
            lp.width = (38 * dp).toInt()
            lp.x = prefs.getInt("ball_x", lp.x)
            lp.y = prefs.getInt("ball_y", lp.y)
        } else {
            ball.visibility = View.GONE
            panel.visibility = View.VISIBLE
            lp.width = baseWidth
            lp.x = prefs.getInt("win_x", (20 * dp).toInt())
            lp.y = prefs.getInt("win_y", (resources.displayMetrics.heightPixels * 0.45f).toInt())
        }
        try { wm.updateViewLayout(root, lp) } catch (_: Exception) {}
    }

    private fun toggleRightNumpad(keyAlpha: Int) {
        rightNumpadMode = !rightNumpadMode
        refreshKeys(keyAlpha)
    }

    private fun refreshKeys(keyAlpha: Int) {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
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
            "esc", "escape" -> sendKeyCode(KeyEvent.KEYCODE_ESCAPE)
            "tab" -> sendKeyCode(KeyEvent.KEYCODE_TAB)
            "backtab", "shift+tab", "btab" -> sendShiftTab()
            "space", "空格" -> sendKeyCode(KeyEvent.KEYCODE_SPACE)
            "enter", "回车" -> sendKeyCode(KeyEvent.KEYCODE_ENTER)
            "del", "backspace", "退格" -> sendKeyCode(KeyEvent.KEYCODE_DEL)
            "pgup" -> sendKeyCode(KeyEvent.KEYCODE_PAGE_UP)
            "pgdn" -> sendKeyCode(KeyEvent.KEYCODE_PAGE_DOWN)
            "up" -> sendKeyCode(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> sendKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            "left" -> sendKeyCode(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> sendKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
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
            normalAction = { sendKeyCode(keyCode) },
            weight = weight,
            isFunc = isFunc
        )
    }

    private fun shiftKey(): KeyDef {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
        return KeyDef(
            normalLabel = "Shift",
            normalAction = {
                shiftOn = !shiftOn
                if (shiftOn) numMode = false
                refreshKeys(keyAlpha)
            },
            weight = 1.45f,
            isModifier = true,
            isFunc = true
        )
    }

    private fun modeKey(): KeyDef {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val alphaPct = prefs.getInt("alpha_pct", 55).coerceIn(15, 95)
        val keyAlpha = (alphaPct * 255 / 100 + 25).coerceIn(45, 235)
        return KeyDef(
            normalLabel = "123",
            numLabel = "ABC",
            normalAction = {
                numMode = !numMode
                if (numMode) shiftOn = false
                refreshKeys(keyAlpha)
            },
            weight = 1.35f,
            isModifier = true,
            isFunc = true
        )
    }

    private fun sendKeyCode(keyCode: Int) {
        dispatchKeySequence(
            listOf(
                Triple(KeyEvent.ACTION_DOWN, keyCode, 0),
                Triple(KeyEvent.ACTION_UP, keyCode, 0)
            )
        )
    }

    private fun sendShiftTab() {
        val shiftMeta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        dispatchKeySequence(
            listOf(
                Triple(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, shiftMeta),
                Triple(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, shiftMeta),
                Triple(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB, shiftMeta),
                Triple(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
            )
        )
    }

    private fun sendChar(ch: Char) {
        val events = kcm.getEvents(charArrayOf(ch)) ?: return
        val seq = events.map { Triple(it.action, it.keyCode, it.metaState) }
        dispatchKeySequence(seq)
    }

    private fun dispatchKeySequence(seq: List<Triple<Int, Int, Int>>) {
        val inj = keyInjector
        if (inj == null) {
            bindShizukuService()
            handler.post {
                Toast.makeText(this, "Shizuku 未连接，请检查 Shizuku 是否已授权", Toast.LENGTH_SHORT).show()
            }
            return
        }
        ioExecutor.execute {
            try {
                for ((idx, item) in seq.withIndex()) {
                    inj.injectKey(item.first, item.second, item.third)
                    if (idx < seq.lastIndex) Thread.sleep(4)
                }
            } catch (_: Throwable) {
                keyInjector = null
                bindShizukuService()
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConn, true)
        } catch (_: Throwable) {}
        overlayRoot?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        overlayRoot = null
        super.onDestroy()
    }
}
