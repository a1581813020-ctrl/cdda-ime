package com.cdda.floatingkeyboard

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager

class PickerActivity : Activity() {
    private var stage = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.postDelayed({
            if (!isFinishing) finishNoAnim()
        }, 12000)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && stage == 0) {
            stage = 1
            window.decorView.postDelayed({
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }, 80)
        } else if (!hasFocus && stage == 1) {
            stage = 2
        } else if (hasFocus && stage == 2) {
            finishNoAnim()
        }
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (stage >= 1) finishNoAnim()
        return super.onTouchEvent(event)
    }

    private fun finishNoAnim() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
