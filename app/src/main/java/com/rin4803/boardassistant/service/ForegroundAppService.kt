package com.rin4803.boardassistant.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.content.Intent

class ForegroundAppService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return
        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        val root = rootInActiveWindow
        val summary = StringBuilder()
        collectText(root, summary, 0)
        sendBroadcast(Intent(ACTION_FOREGROUND_APP).setPackage(packageName)
            .putExtra("package", pkg).putExtra("label", app)
            .putExtra("windowClass", event.className?.toString() ?: "")
            .putExtra("contentSummary", summary.toString().take(1200)))
    }
    private fun collectText(node: android.view.accessibility.AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > 8 || out.length > 1200) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) out.append(text).append(' ')
        if (desc.isNotEmpty()) out.append(desc).append(' ')
        for (i in 0 until node.childCount) collectText(node.getChild(i), out, depth + 1)
    }
    override fun onInterrupt() = Unit
    companion object { const val ACTION_FOREGROUND_APP = "com.rin4803.boardassistant.FOREGROUND_APP" }
}
