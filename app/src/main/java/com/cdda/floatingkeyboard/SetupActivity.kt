package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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

class SetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        box.addView(title("CDDA 专用半透明悬浮键盘 2.4", 19f))

        box.addView(Button(this).apply {
            text = "1. 去系统设置启用【CDDA悬浮键盘】"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        })

        box.addView(Button(this).apply {
            text = "2. 切换当前输入法为【CDDA悬浮键盘】"
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        })

        box.addView(Button(this).apply {
            text = "3. 授予【悬浮窗权限】（点小灰球无误触开关键盘）"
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

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        switchRow.addView(Button(this).apply {
            text = "开启悬浮开关球"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@SetupActivity)) {
                    Toast.makeText(this@SetupActivity, "请先点第 3 步授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                prefs.edit().putBoolean("ball_mode", true).apply()
                FloatingSwitcherService.sendAction(this@SetupActivity, FloatingSwitcherService.ACTION_SHOW_BALL)
                Toast.makeText(this@SetupActivity, "悬浮开关球已开启（长按小球关闭）", Toast.LENGTH_SHORT).show()
            }
        })
        switchRow.addView(Button(this).apply {
            text = "关闭悬浮球"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                prefs.edit().putBoolean("ball_mode", false).apply()
                stopService(Intent(this@SetupActivity, FloatingSwitcherService::class.java))
                Toast.makeText(this@SetupActivity, "悬浮开关球已关闭", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(switchRow)

        val alphaPercent = prefs.getInt("alpha_pct", 55)
        val tvAlpha = title("背景不透明度：$alphaPercent%")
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
        val tvScale = title("键盘大小比例：$scalePercent%")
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

        box.addView(title("顶部 8 个自定义按键（填任意字符/符号，也可填 Esc、Tab、BackTab、Space）："))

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
                Toast.makeText(this@SetupActivity, "已保存！切回游戏即可生效", Toast.LENGTH_SHORT).show()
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
            text = "重置悬浮窗位置回默认角落"
            setOnClickListener {
                prefs.edit().remove("pos_tx").remove("pos_ty").apply()
                Toast.makeText(this@SetupActivity, "位置已重置", Toast.LENGTH_SHORT).show()
            }
        })

        box.addView(title("点击下面测试框试用（点 ✕ 缩成小球，点小球重新弹出）："))
        box.addView(EditText(this).apply {
            hint = "点这里呼出键盘测试..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        })

        setContentView(root)
    }
}
