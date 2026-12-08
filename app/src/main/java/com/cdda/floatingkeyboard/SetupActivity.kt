package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class SetupActivity : Activity() {

    private lateinit var tvStatus: TextView

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Shizuku 授权成功！", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Shizuku 授权被拒绝", Toast.LENGTH_SHORT).show()
        }
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permListener)

        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(18), px(20), px(24))
        }
        root.addView(box)

        fun title(text: String, size: Float = 16f) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, px(12), 0, px(6))
        }

        box.addView(title("CDDA 悬浮键盘 3.0（Shizuku 不遮底栏版）", 19f))

        tvStatus = title("", 14f).apply {
            setTextColor(Color.parseColor("#CCCCCC"))
        }
        box.addView(tvStatus)

        box.addView(Button(this).apply {
            text = "1. 授予【悬浮窗权限】"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@SetupActivity)) {
                    Toast.makeText(this@SetupActivity, "悬浮窗权限已开启！", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
        })

        box.addView(Button(this).apply {
            text = "2. 授予【Shizuku 权限】"
            setOnClickListener {
                if (!Shizuku.pingBinder()) {
                    Toast.makeText(this@SetupActivity, "未检测到 Shizuku 运行，请先启动 Shizuku", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this@SetupActivity, "Shizuku 已授权！", Toast.LENGTH_SHORT).show()
                } else {
                    Shizuku.requestPermission(101)
                }
                refreshStatus()
            }
        })

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        switchRow.addView(Button(this).apply {
            text = "3. 开启悬浮键盘"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@SetupActivity)) {
                    Toast.makeText(this@SetupActivity, "请先点第 1 步授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this@SetupActivity, "请先启动并授权 Shizuku（第 2 步）", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val svc = Intent(this@SetupActivity, FloatingSwitcherService::class.java)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                Toast.makeText(this@SetupActivity, "悬浮键盘已开启！直接切进游戏即可", Toast.LENGTH_SHORT).show()
            }
        })
        switchRow.addView(Button(this).apply {
            text = "关闭悬浮键盘"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                stopService(Intent(this@SetupActivity, FloatingSwitcherService::class.java))
                Toast.makeText(this@SetupActivity, "悬浮键盘已关闭", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(switchRow)

        box.addView(Button(this).apply {
            text = "（可选）把系统输入法切回微信输入法"
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        })

        val alphaPercent = prefs.getInt("alpha_pct", 55)
        val tvAlpha = title("背景不透明度：$alphaPercent%（重启悬浮键盘生效）")
        box.addView(tvAlpha)

        box.addView(SeekBar(this).apply {
            max = 80
            progress = (alphaPercent - 15).coerceIn(0, 80)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 15
                    tvAlpha.text = "背景不透明度：$v%"
                    prefs.edit().putInt("alpha_pct", v).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        val scalePercent = prefs.getInt("scale_pct", 100)
        val tvScale = title("键盘大小比例：$scalePercent%（重启悬浮键盘生效）")
        box.addView(tvScale)

        box.addView(SeekBar(this).apply {
            max = 60
            progress = (scalePercent - 70).coerceIn(0, 60)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 70
                    tvScale.text = "键盘大小比例：$v%"
                    prefs.edit().putInt("scale_pct", v).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        box.addView(title("顶部 8 个自定义按键（支持任意字符/符号，及 Esc、Tab、BackTab、Space）："))

        val defaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
        val editors = mutableListOf<EditText>()

        for (rowIdx in 0..1) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = px(8) }
            }
            for (colIdx in 0..3) {
                val idx = rowIdx * 4 + colIdx
                val et = EditText(this).apply {
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setHintTextColor(Color.GRAY)
                    hint = "键${idx + 1}"
                    setText(prefs.getString("custom_$idx", defaults[idx]) ?: defaults[idx])
                    isSingleLine = true
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#2A2C33"))
                        cornerRadius = 6f * dp
                        setStroke(px(1), Color.parseColor("#555866"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, px(44), 1f).apply {
                        leftMargin = px(4)
                        rightMargin = px(4)
                    }
                }
                editors.add(et)
                row.addView(et)
            }
            box.addView(row)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        btnRow.addView(Button(this).apply {
            text = "保存自定义按键"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (i in 0..7) {
                    ed.putString("custom_$i", editors[i].text.toString())
                }
                ed.apply()
                // 若悬浮键盘正在运行，顺手重启刷新外观和按键
                if (Settings.canDrawOverlays(this@SetupActivity) &&
                    Shizuku.pingBinder() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                ) {
                    val svc = Intent(this@SetupActivity, FloatingSwitcherService::class.java)
                    stopService(svc)
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                }
                Toast.makeText(this@SetupActivity, "已保存并刷新悬浮键盘！", Toast.LENGTH_SHORT).show()
            }
        })
        btnRow.addView(Button(this).apply {
            text = "恢复默认"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (i in 0..7) {
                    editors[i].setText(defaults[i])
                    ed.putString("custom_$i", defaults[i])
                }
                ed.apply()
                Toast.makeText(this@SetupActivity, "已恢复默认按键", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(btnRow)

        box.addView(Button(this).apply {
            text = "重置悬浮位置回默认角落"
            setOnClickListener {
                prefs.edit().remove("win_x").remove("win_y").remove("ball_x").remove("ball_y").apply()
                Toast.makeText(this@SetupActivity, "位置已重置", Toast.LENGTH_SHORT).show()
            }
        })

        setContentView(root)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    private fun refreshStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        val shizukuRunning = try { Shizuku.pingBinder() } catch (_: Throwable) { false }
        val shizukuPerm = if (shizukuRunning) {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        tvStatus.text = buildString {
            append("悬浮窗权限：").append(if (overlayOk) "已开启" else "未开启")
            append("  |  Shizuku：").append(
                when {
                    !shizukuRunning -> "未运行"
                    shizukuPerm -> "已授权"
                    else -> "未授权"
                }
            )
        }
    }
}
