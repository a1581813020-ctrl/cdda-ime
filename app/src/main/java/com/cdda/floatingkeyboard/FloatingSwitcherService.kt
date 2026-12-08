package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class FloatingSwitcherService : Service() {

    private var windowManager: WindowManager? = null
    private var floatBtn: TextView? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotice()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        showFloatingButton()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun startForegroundNotice() {
        val channelId = "cdda_ime_switcher"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(channelId, "输入法悬浮切换球", NotificationManager.IMPORTANCE_MIN)
            nm.createNotificationChannel(ch)
            val n = Notification.Builder(this, channelId)
                .setContentTitle("CDDA悬浮切换球运行中")
                .setContentText("点击屏幕上 🌐 即可随时切换输入法")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .build()
            startForeground(1001, n)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingButton() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val dp = resources.displayMetrics.density
        val size = (38 * dp).toInt()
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

        val btn = TextView(this).apply {
            text = "🌐"
            textSize = 17f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(155, 24, 26, 34))
                setStroke((1.5f * dp).toInt(), Color.argb(180, 140, 150, 175))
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
            Toast.makeText(this, "悬浮切换球已关闭", Toast.LENGTH_SHORT).show()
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
                    if (moved) {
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
                        val i = Intent(this, PickerActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                            )
                        }
                        startActivity(i)
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(btn, lp)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        floatBtn?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {}
        }
        floatBtn = null
        super.onDestroy()
    }
}
