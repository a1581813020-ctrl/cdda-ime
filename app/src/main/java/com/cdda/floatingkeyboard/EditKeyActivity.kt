package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

class EditKeyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle("修改按键 / 选择宏")

        val mode = intent.getStringExtra("mode") ?: "bottom"
        val index = intent.getIntExtra("index", -1)
        val current = intent.getStringExtra("current") ?: ""
        if (index < 0) {
            finish()
            return
        }

        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#1A1B20"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(14), px(16), px(16))
        }
        root.addView(box)

        box.addView(TextView(this).apply {
            text = "输入单个字母/符号、特殊键名（如 Esc、Tab、BackTab、123）或你设定的宏名称："
            textSize = 13f
            setTextColor(Color.parseColor("#CCCCCC"))
            setPadding(0, 0, 0, px(8))
        })

        val et = EditText(this).apply {
            setText(current)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "留空保存即删除"
            isSingleLine = true
        }
        box.addView(et)

        // 若已定义宏，列出快捷点选填入按钮
        val macroObj = try {
            JSONObject(prefs.getString("macros_json", "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val macroNames = mutableListOf<String>()
        val keys = macroObj.keys()
        while (keys.hasNext()) macroNames.add(keys.next())

        if (macroNames.isNotEmpty()) {
            box.addView(TextView(this).apply {
                text = "点击快速填入已保存的宏："
                textSize = 12f
                setTextColor(Color.parseColor("#AAAAAA"))
                setPadding(0, px(8), 0, px(4))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (mName in macroNames.take(4)) {
                row.addView(Button(this).apply {
                    text = mName
                    textSize = 12f
                    setOnClickListener { et.setText(mName) }
                })
            }
            box.addView(row)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(12), 0, 0)
        }
        btnRow.addView(Button(this).apply {
            text = "保存"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val newVal = et.text.toString().trim()
                saveChange(prefs, mode, index, newVal)
                CddaImeService.activeInstance?.reloadAfterEdit()
                Toast.makeText(this@EditKeyActivity, if (newVal.isEmpty()) "已删除" else "已修改为：$newVal", Toast.LENGTH_SHORT).show()
                finish()
            }
        })
        btnRow.addView(Button(this).apply {
            text = "删除此键"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                saveChange(prefs, mode, index, "")
                CddaImeService.activeInstance?.reloadAfterEdit()
                Toast.makeText(this@EditKeyActivity, "已删除", Toast.LENGTH_SHORT).show()
                finish()
            }
        })
        btnRow.addView(Button(this).apply {
            text = "取消"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { finish() }
        })
        box.addView(btnRow)

        setContentView(root)
    }

    private fun saveChange(prefs: android.content.SharedPreferences, mode: String, index: Int, newVal: String) {
        if (mode == "full") {
            prefs.edit().putString("custom_$index", newVal).apply()
            return
        }
        val listKey = if (mode == "left") "slim_left_list" else "slim_bottom_list"
        val defaultStr = if (mode == "left") CddaImeService.DEFAULT_LEFT_STR else CddaImeService.DEFAULT_BOT_STR
        val raw = prefs.getString(listKey, defaultStr) ?: defaultStr
        val list = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (index in list.indices) {
            if (newVal.isEmpty()) {
                list.removeAt(index)
            } else {
                list[index] = newVal
            }
            prefs.edit().putString(listKey, list.joinToString(" ")).apply()
        }
    }
}
