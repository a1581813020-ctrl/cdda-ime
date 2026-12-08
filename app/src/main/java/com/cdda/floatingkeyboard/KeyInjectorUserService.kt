package com.cdda.floatingkeyboard

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method
import kotlin.system.exitProcess

class KeyInjectorUserService : IKeyInjector.Stub() {

    private var inputManagerObj: Any? = null
    private var injectMethod: Method? = null

    init {
        try {
            HiddenApiBypass.addHiddenApiExemptions("")
        } catch (_: Throwable) {}
        initInputManager()
    }

    @SuppressLint("PrivateApi")
    private fun initInputManager() {
        val candidates = listOf(
            "android.hardware.input.InputManagerGlobal",
            "android.hardware.input.InputManager"
        )
        for (clsName in candidates) {
            try {
                val cls = Class.forName(clsName)
                val getInst = cls.getMethod("getInstance")
                val inst = getInst.invoke(null)
                val inj = cls.getMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType
                )
                if (inst != null) {
                    inputManagerObj = inst
                    injectMethod = inj
                    return
                }
            } catch (_: Throwable) {}
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun injectKey(action: Int, keyCode: Int, metaState: Int) {
        val im = inputManagerObj
        val method = injectMethod
        if (im != null && method != null) {
            try {
                val now = SystemClock.uptimeMillis()
                val ev = KeyEvent(
                    now,
                    now,
                    action,
                    keyCode,
                    0,
                    metaState,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0,
                    0,
                    InputDevice.SOURCE_KEYBOARD
                )
                method.invoke(im, ev, 0)
                return
            } catch (_: Throwable) {}
        }

        // 兜底方案：若系统强力限制反射，则走 shell input 命令
        if (action == KeyEvent.ACTION_DOWN) {
            try {
                Runtime.getRuntime().exec(arrayOf("input", "keyevent", keyCode.toString())).waitFor()
            } catch (_: Throwable) {}
        }
    }
}
