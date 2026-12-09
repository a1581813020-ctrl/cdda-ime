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

        fun title(text: String, size: Float = 15f) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, px(12), 0, px(6))
        }

        box.addView(title("CDDA 专用半透明悬浮键盘 2.5（双模式版）", 19f))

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

        fun buildEditorGrid(
            headerText: String,
            prefPrefix: String,
            defaults: List<String>,
            hintPrefix: String
        ): List<EditText> {
            box.addView(title(headerText))
            val list = mutableListOf<EditText>()
            val rowCount = (defaults.size + 3) / 4
            for (r in 0 until rowCount) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = px(8) }
                }
                for (c in 0..3) {
                    val idx = r * 4 + c
                    if (idx < defaults.size) {
                        val et = EditText(this).apply {
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            setHintTextColor(Color.GRAY)
                            hint = "$hintPrefix${idx + 1}"
                            setText(prefs.getString("${prefPrefix}_$idx", defaults[idx]) ?: defaults[idx])
                            isSingleLine = true
                            background = GradientDrawable().apply {
                                setColor(Color.parseColor("#2A2C33"))
                                cornerRadius = 6f * dp
                                setStroke(px(1), Color.parseColor("#555866"))
                            }
                            layoutParams = LinearLayout.LayoutParams(0, px(42), 1f).apply {
                                leftMargin = px(4)
                                rightMargin = px(4)
                            }
                        }
                        list.add(et)
                        row.addView(et)
                    }
                }
                box.addView(row)
            }
            return list
        }

        val hintNote = TextView(this).apply {
            text = "提示：支持任意字符/符号（区分大小写），或特殊键 Esc、Tab、BackTab、Space、Enter、Del、PgUp、PgDn、↑、↓、←、→。极简模式格子留空则自动隐藏。"
            textSize = 12f
            setTextColor(Color.parseColor("#AAAAAA"))
            setPadding(0, px(8), 0, px(4))
        }
        box.addView(hintNote)

        val fullDefaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
        val fullEditors = buildEditorGrid("【全键盘模式】顶部 8 个自定义按键：", "custom", fullDefaults, "键")

        val leftDefaults = listOf("Esc", "Tab", "↑", "↓", "←", "→", "V", "BackTab")
        val leftEditors = buildEditorGrid("【CDDA 极简模式】左侧一列（最多 8 键）：", "slim_left", leftDefaults, "左")

        val bottomDefaults = listOf("o", "m", "i", "e", "g", "s", "a", "/", "&", "*", "c", "d")
        val bottomEditors = buildEditorGrid("【CDDA 极简模式】底部一排（最多 12 键）：", "slim_bottom", bottomDefaults, "底")

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(8) }
        }
        btnRow.addView(Button(this).apply {
            text = "保存所有自定义按键"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (i in fullEditors.indices) ed.putString("custom_$i", fullEditors[i].text.toString())
                for (i in leftEditors.indices) ed.putString("slim_left_$i", leftEditors[i].text.toString())
                for (i in bottomEditors.indices) ed.putString("slim_bottom_$i", bottomEditors[i].text.toString())
                ed.apply()
                Toast.makeText(this@SetupActivity, "已保存！切回游戏即可生效", Toast.LENGTH_SHORT).show()
            }
        })
        btnRow.addView(Button(this).apply {
            text = "恢复全部默认"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (i in fullDefaults.indices) {
                    fullEditors[i].setText(fullDefaults[i])
                    ed.putString("custom_$i", fullDefaults[i])
                }
                for (i in leftDefaults.indices) {
                    leftEditors[i].setText(leftDefaults[i])
                    ed.putString("slim_left_$i", leftDefaults[i])
                }
                for (i in bottomDefaults.indices) {
                    bottomEditors[i].setText(bottomDefaults[i])
                    ed.putString("slim_bottom_$i", bottomDefaults[i])
                }
                ed.apply()
                Toast.makeText(this@SetupActivity, "已恢复全部默认按键", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(btnRow)

        box.addView(Button(this).apply {
            text = "重置所有键盘/双栏悬浮位置"
            setOnClickListener {
                prefs.edit()
                    .remove("pos_tx").remove("pos_ty")
                    .remove("left_tx").remove("left_ty")
                    .remove("bot_tx").remove("bot_ty")
                    .apply()
                Toast.makeText(this@SetupActivity, "全部位置已重置", Toast.LENGTH_SHORT).show()
            }
        })

        box.addView(title("点击下面测试框试用（点顶栏【极简】可切换左列+底排模式）："))
        box.addView(EditText(this).apply {
            hint = "点这里呼出键盘测试..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        })

        setContentView(root)
    }
}
