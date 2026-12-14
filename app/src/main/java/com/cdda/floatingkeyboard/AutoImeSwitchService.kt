package com.cdda.floatingkeyboard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

class AutoImeSwitchService : AccessibilityService() {

    private var currentApp: String? = null
    private var imePackages: Set<String> = emptySet()
    private var lastImeRefreshTime = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        refreshImePackages()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        if (ev.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val prefs = getSharedPreferences("cdda_ime_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_switch_enabled", true)) return

        val pkg = ev.packageName?.toString() ?: return
        if (pkg.isBlank() || pkg == currentApp) return

        val now = System.currentTimeMillis()
        if (now - lastImeRefreshTime > 5000L || imePackages.isEmpty()) {
            refreshImePackages()
            lastImeRefreshTime = now
        }

        // 忽略输入法自身弹窗、本应用、系统界面、桌面启动器与非桌面弹窗
        if (pkg in imePackages || pkg == packageName || pkg == "android" || pkg == "com.android.systemui") {
            return
        }
        val homePkg = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
        if (pkg == homePkg) return
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return

        val currentIme = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: ""

        // 离开旧 App 时，保存它最后使用的输入法
        val prevApp = currentApp
        if (!prevApp.isNullOrBlank() && currentIme.isNotBlank()) {
            prefs.edit().putString("app_ime_$prevApp", currentIme).apply()
        }

        currentApp = pkg

        // 进入新 App 时，如果记录过它的专属输入法且当前不是它，自动切过去
        val targetIme = prefs.getString("app_ime_$pkg", null) ?: return
        if (targetIme != currentIme && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val enabledIds = imm.enabledInputMethodList.map { it.id }
            if (targetIme in enabledIds) {
                softKeyboardController.switchToInputMethod(targetIme)
            }
        }
    }

    private fun refreshImePackages() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imePackages = imm.inputMethodList.map { it.packageName }.toSet()
    }

    override fun onInterrupt() {}
}
