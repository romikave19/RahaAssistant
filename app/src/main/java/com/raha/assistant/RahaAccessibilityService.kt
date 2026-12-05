package com.raha.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class RahaAccessibilityService : AccessibilityService() {
    companion object {
        var instance: RahaAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun clickShutterButton() {
        Handler(Looper.getMainLooper()).postDelayed({
            val root = rootInActiveWindow
            if (root != null && findAndClickShutter(root)) {
                return@postDelayed
            }
            // اگر دکمه با متن پیدا نشد، لمس دقیق محل دکمه شاتر پایین صفحه
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val dm = resources.displayMetrics
                val x = dm.widthPixels / 2f
                val y = dm.heightPixels * 0.86f
                val path = Path().apply { moveTo(x, y) }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
                    .build()
                dispatchGesture(gesture, null, null)
            }
        }, 2500)
    }

    private fun findAndClickShutter(node: AccessibilityNodeInfo): Boolean {
        val desc = node.contentDescription?.toString()?.lowercase() ?: ""
        val id = node.viewIdResourceName?.lowercase() ?: ""
        if (node.isClickable && (desc.contains("shutter") || desc.contains("take") || desc.contains("عکس") || desc.contains("گرفتن") || id.contains("shutter"))) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndClickShutter(child)) return true
        }
        return false
    }
}
