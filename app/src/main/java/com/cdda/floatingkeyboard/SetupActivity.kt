package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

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
            setPadding(px(20), px(20), px(20), px(20))
        }
        root.addView(box)

        fun title(text: String) = TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, px(12), 0, px(8))
        }

        box.addView(title("CDDA 专用半透明悬浮键盘"))

        val btnEnable = Button(this).apply {
            text = "1. 去系统设置启用【CDDA悬浮键盘】"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        }
        box.addView(btnEnable)

        val btnSwitch = Button(this).apply {
            text = "2. 切换当前输入法为【CDDA悬浮键盘】"
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }
        box.addView(btnSwitch)

        val alphaPercent = prefs.getInt("alpha_pct", 55)
        val tvAlpha = title("背景不透明度：$alphaPercent%")
        box.addView(tvAlpha)

        val sbAlpha = SeekBar(this).apply {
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
        }
        box.addView(sbAlpha)

        val scalePercent = prefs.getInt("scale_pct", 100)
        val tvScale = title("键盘大小比例：$scalePercent%")
        box.addView(tvScale)

        val sbScale = SeekBar(this).apply {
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
        }
        box.addView(sbScale)

        val btnResetPos = Button(this).apply {
            text = "重置悬浮窗位置回右下角"
            setOnClickListener {
                prefs.edit().remove("pos_tx").remove("pos_ty").apply()
            }
        }
        box.addView(btnResetPos)

        box.addView(title("点下面输入框可直接测试拖动和按键："))
        val etTest = EditText(this).apply {
            hint = "点这里呼出键盘测试（按住顶部横条拖动位置）"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        box.addView(etTest)

        setContentView(root)
    }
}
