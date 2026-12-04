package com.rin4803.boardassistant.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.content.Intent

class ForegroundAppService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return
        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        sendBroadcast(Intent(ACTION_FOREGROUND_APP).setPackage(packageName).putExtra("package", pkg).putExtra("label", app))
    }
    override fun onInterrupt() = Unit
    companion object { const val ACTION_FOREGROUND_APP = "com.rin4803.boardassistant.FOREGROUND_APP" }
}
