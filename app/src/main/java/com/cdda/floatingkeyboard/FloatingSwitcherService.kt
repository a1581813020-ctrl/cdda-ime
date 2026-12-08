package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.abs

class KeyboardBallView(context: Context) : View(context) {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#D4D4D4")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D4D4D4")
    }
    private val boxRect = RectF()
    private val keyRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        strokePaint.strokeWidth = 1.4f * dp
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = w * 0.24f
        val padY = h * 0.31f

        boxRect.set(padX, padY, w - padX, h - padY)
        canvas.drawRoundRect(boxRect, 2.5f * dp, 2.5f * dp, strokePaint)

        // 内部画两排迷你按键点 + 底部空格条
        val innerL = padX + 2.6f * dp
        val innerR = w - padX - 2.6f * dp
        val row1Y = padY + (boxRect.height() * 0.28f)
        val row2Y = padY + (boxRect.height() * 0.52f)
        val row3Y = padY + (boxRect.height() * 0.76f)
        val dotW = (innerR - innerL) / 4.5f
        val dotH = 1.6f * dp

        for (i in 0..3) {
            val x = innerL + i * ((innerR - innerL - dotW) / 3f)
            keyRect.set(x, row1Y - dotH / 2, x + dotW, row1Y + dotH / 2)
            canvas.drawRect(keyRect, fillPaint)
            keyRect.set(x, row2Y - dotH / 2, x + dotW, row2Y + dotH / 2)
            canvas.drawRect(keyRect, fillPaint)
        }
        keyRect.set(innerL + 2f * dp, row3Y - dotH / 2, innerR - 2f * dp, row3Y + dotH / 2)
        canvas.drawRect(keyRect, fillPaint)
    }
}

class FloatingSwitcherService : Service() {

    companion object {
        const val ACTION_SHOW_BALL = "com.cdda.floatingkeyboard.SHOW_BALL"
        const val ACTION_HIDE_BALL = "com.cdda.floatingkeyboard.HIDE_BALL"

        @Volatile
        var isServiceRunning = false

        fun sendAction(ctx: Context, action: String) {
            val i = Intent(ctx, FloatingSwitcherService::class.java).apply {
                this.action = action
            }
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var floatBtn: KeyboardBallView? = null
    private var wmParams: WindowManager.LayoutParams? = null
    private var ballAdded = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        startForegroundNotice()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        initBallView()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (floatBtn == null) initBallView()
        when (intent?.action) {
            ACTION_HIDE_BALL -> hideBall()
            else -> showBall()
        }
        return START_STICKY
    }

    private fun startForegroundNotice() {
        val channelId = "cdda_ime_switcher"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(channelId, "CDDA悬浮键盘开关球", NotificationManager.IMPORTANCE_MIN)
            nm.createNotificationChannel(ch)
            val n = Notification.Builder(this, channelId)
                .setContentTitle("CDDA悬浮开关球运行中")
                .setContentText("点击小键盘圆球即可直接打开悬浮键盘")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .build()
            startForeground(1001, n)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initBallView() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val dp = resources.displayMetrics.density
        val size = (40 * dp).toInt()
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)

        val overlayType = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            size,
            size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("ball_x", (20 * dp).toInt())
            y = prefs.getInt("ball_y", (160 * dp).toInt())
        }
        wmParams = lp

        val btn = KeyboardBallView(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(155, 22, 22, 22))
                setStroke((1.5f * dp).toInt(), Color.argb(175, 130, 130, 130))
            }
        }
        floatBtn = btn

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false

        val longPressTask = Runnable {
            longPressed = true
            prefs.edit().putBoolean("ball_mode", false).apply()
            Toast.makeText(this, "悬浮开关球已关闭", Toast.LENGTH_SHORT).show()
            stopSelf()
        }

        btn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPressTask, 650)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > 8 || abs(dy) > 8) {
                        moved = true
                        handler.removeCallbacks(longPressTask)
                    }
                    if (moved && ballAdded) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        try {
                            wm.updateViewLayout(btn, lp)
                        } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    if (moved) {
                        prefs.edit().putInt("ball_x", lp.x).putInt("ball_y", lp.y).apply()
                    } else if (!longPressed && ev.actionMasked == MotionEvent.ACTION_UP) {
                        onBallClicked()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun onBallClicked() {
        val currentIme = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: ""
        val isOurs = currentIme.startsWith(packageName)
        val ime = CddaImeService.activeInstance

        if (isOurs && ime != null) {
            ime.showFromBall()
        } else {
            // 如果当前切去了微信输入法等其他输入法，弹出选择框快速切回
            val i = Intent(this, PickerActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            startActivity(i)
        }
    }

    private fun showBall() {
        val wm = windowManager ?: return
        val btn = floatBtn ?: return
        val lp = wmParams ?: return
        if (!ballAdded) {
            try {
                wm.addView(btn, lp)
                ballAdded = true
            } catch (_: Exception) {}
        }
    }

    private fun hideBall() {
        val wm = windowManager ?: return
        val btn = floatBtn ?: return
        if (ballAdded) {
            try {
                wm.removeView(btn)
            } catch (_: Exception) {}
            ballAdded = false
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        handler.removeCallbacksAndMessages(null)
        hideBall()
        floatBtn = null
        super.onDestroy()
    }
}
