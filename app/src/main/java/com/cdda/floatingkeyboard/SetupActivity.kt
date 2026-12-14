package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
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

    private lateinit var tvAutoStatus: TextView
    private lateinit var btnAutoToggle: Button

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

        box.addView(title("CDDA 专用半透明悬浮键盘 2.9", 19f))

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

        tvAutoStatus = title("", 14f).apply {
            setTextColor(Color.parseColor("#CCCCCC"))
        }
        box.addView(tvAutoStatus)

        box.addView(Button(this).apply {
            text = "4. 开启【按 App 自动记忆切换】无障碍服务"
            setOnClickListener {
                Toast.makeText(
                    this@SetupActivity,
                    "在无障碍里找到【CDDA输入法自动记忆切换】打开即可（若提示受限，去应用信息右上角允许受限设置）",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        })

        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        btnAutoToggle = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val cur = prefs.getBoolean("auto_switch_enabled", true)
                prefs.edit().putBoolean("auto_switch_enabled", !cur).apply()
                refreshAutoStatus()
            }
        }
        autoRow.addView(btnAutoToggle)
        autoRow.addView(Button(this).apply {
            text = "清空各 App 记忆"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (k in prefs.all.keys) {
                    if (k.startsWith("app_ime_")) ed.remove(k)
                }
                ed.apply()
                refreshAutoStatus()
                Toast.makeText(this@SetupActivity, "已清空所有 App 的输入法记忆", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(autoRow)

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

        val fullDefaults = listOf("o", "m", "i", "e", "g", "/", "&", "*")
        box.addView(title("【全键盘模式】顶部 8 个自定义按键："))
        val fullEditors = mutableListOf<EditText>()
        for (r in 0..1) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = px(8) }
            }
            for (c in 0..3) {
                val idx = r * 4 + c
                val et = EditText(this).apply {
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setHintTextColor(Color.GRAY)
                    hint = "键${idx + 1}"
                    setText(prefs.getString("custom_$idx", fullDefaults[idx]) ?: fullDefaults[idx])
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
                fullEditors.add(et)
                row.addView(et)
            }
            box.addView(row)
        }

        val defaultLeftStr = "Esc Tab BackTab PgUp PgDn < > x X V @ M Y O C D N L H ; \" | $ ! S Z z b h j k l n q u y"
        val defaultBotStr = "o m i e g d c s / a E f F w W T t r R p P B G \\ & * ( + _ = I U v , . ? Del Space Enter"

        fun loadOrMigrate(listKey: String, oldPrefix: String, oldCount: Int, fallback: String): String {
            val saved = prefs.getString(listKey, null)
            if (saved != null) return saved
            val migrated = (0 until oldCount).mapNotNull { i ->
                prefs.getString("${oldPrefix}_$i", null)?.trim()?.takeIf { it.isNotEmpty() }
            }
            return if (migrated.isNotEmpty()) migrated.joinToString(" ") else fallback
        }

        val hintNote = TextView(this).apply {
            text = "下面两个框【无数量上限】！用空格或换行隔开每个按键（也可填 123 唤出数字九宫格，或 Esc Tab BackTab Space Enter Del PgUp PgDn）。"
            textSize = 12f
            setTextColor(Color.parseColor("#AAAAAA"))
            setPadding(0, px(10), 0, px(4))
        }
        box.addView(hintNote)

        val tvLeftCount = title("【CDDA 极简模式】左侧栏按键（竖排）：")
        box.addView(tvLeftCount)

        val etLeftList = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "用空格分隔按键..."
            setText(loadOrMigrate("slim_left_list", "slim_left", 8, defaultLeftStr))
            minLines = 3
            setPadding(px(10), px(10), px(10), px(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2A2C33"))
                cornerRadius = 6f * dp
                setStroke(px(1), Color.parseColor("#555866"))
            }
        }
        box.addView(etLeftList)

        val tvBotCount = title("【CDDA 极简模式】底部栏按键（横排）：")
        box.addView(tvBotCount)

        val etBotList = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "用空格分隔按键..."
            setText(loadOrMigrate("slim_bottom_list", "slim_bottom", 12, defaultBotStr))
            minLines = 3
            setPadding(px(10), px(10), px(10), px(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2A2C33"))
                cornerRadius = 6f * dp
                setStroke(px(1), Color.parseColor("#555866"))
            }
        }
        box.addView(etBotList)

        fun updateCountLabels() {
            val lc = etLeftList.text.toString().trim().split(Regex("\\s+")).count { it.isNotEmpty() }
            val bc = etBotList.text.toString().trim().split(Regex("\\s+")).count { it.isNotEmpty() }
            tvLeftCount.text = "【CDDA 极简模式】左侧栏按键（竖排，当前 $lc 个）："
            tvBotCount.text = "【CDDA 极简模式】底部栏按键（横排，当前 $bc 个）："
        }
        updateCountLabels()

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateCountLabels() }
        }
        etLeftList.addTextChangedListener(watcher)
        etBotList.addTextChangedListener(watcher)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(10) }
        }
        btnRow.addView(Button(this).apply {
            text = "保存所有自定义按键"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val ed = prefs.edit()
                for (i in fullEditors.indices) ed.putString("custom_$i", fullEditors[i].text.toString())
                ed.putString("slim_left_list", etLeftList.text.toString())
                ed.putString("slim_bottom_list", etBotList.text.toString())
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
                etLeftList.setText(defaultLeftStr)
                etBotList.setText(defaultBotStr)
                ed.putString("slim_left_list", defaultLeftStr)
                ed.putString("slim_bottom_list", defaultBotStr)
                ed.apply()
                Toast.makeText(this@SetupActivity, "已恢复全部默认按键", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(btnRow)

        box.addView(Button(this).apply {
            text = "重置所有键盘/双栏/数字弹窗位置"
            setOnClickListener {
                prefs.edit()
                    .remove("pos_tx").remove("pos_ty")
                    .remove("left_tx").remove("left_ty")
                    .remove("bot_tx").remove("bot_ty")
                    .remove("num_tx").remove("num_ty")
                    .apply()
                Toast.makeText(this@SetupActivity, "全部位置已重置", Toast.LENGTH_SHORT).show()
            }
        })

        box.addView(title("点击下面测试框试用："))
        box.addView(EditText(this).apply {
            hint = "点这里呼出键盘测试..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        })

        setContentView(root)
        refreshAutoStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshAutoStatus()
    }

    private fun refreshAutoStatus() {
        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )?.contains(packageName) == true
        val switchOn = prefs.getBoolean("auto_switch_enabled", true)
        val count = prefs.all.keys.count { it.startsWith("app_ime_") }
        tvAutoStatus.text = "无障碍自动切换：${if (enabled) "已授权运行" else "未开启"}  |  已记忆 App：$count 个"
        btnAutoToggle.text = if (switchOn) "自动切换：开（点此暂停）" else "自动切换：已暂停（点此恢复）"
    }
}
