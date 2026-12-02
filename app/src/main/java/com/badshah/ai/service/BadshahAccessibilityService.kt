package com.badshah.ai.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.badshah.ai.core.AutoSend

/**
 * 1) Lock fallback (GLOBAL_ACTION_LOCK_SCREEN).
 * 2) WhatsApp auto-send: sirf tab jab AutoSend armed ho (Badshah ne abhi text ke saath chat kholi hai).
 *    WhatsApp ka Send button dhundkar dabata hai. accessibility_config.xml mein sirf WhatsApp packages allowed hain.
 *    Events + 350 ms polling dono se try hota hai, double-send AutoSend ke "done" flag se rukta hai.
 */
class BadshahAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: BadshahAccessibilityService? = null

        // Chat khulne ki jagah aane wale error dialogs (editable box ke andar ka text ignore hota hai)
        private val problemTexts = listOf("not on WhatsApp", "isn't on WhatsApp", "Invite to WhatsApp", "url is invalid")
    }

    private val h = Handler(Looper.getMainLooper())

    private val poll = object : Runnable {
        override fun run() {
            if (!AutoSend.isArmed()) return
            trySend()
            if (AutoSend.isArmed()) h.postDelayed(this, 350)
        }
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    /** AutoSend.arm() se bulaya jata hai. */
    fun startSendPolling() {
        h.removeCallbacks(poll)
        h.postDelayed(poll, 700)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !AutoSend.isArmed()) return
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        trySend()
    }

    private fun trySend() {
        if (!AutoSend.isArmed()) return
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return

        if (hasProblem(root)) {
            AutoSend.failed("Ye number WhatsApp par nahi hai ya galat hai.")
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 500)
            return
        }
        val send = findSend(root, pkg) ?: return
        if (tap(send)) {
            AutoSend.sent()
            // chat se bahar: home screen par, taaki phone WhatsApp ke andar atka na rahe
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 900)
        }
    }

    private fun hasProblem(root: AccessibilityNodeInfo): Boolean =
        problemTexts.any { t -> root.findAccessibilityNodeInfosByText(t).any { !it.isEditable && it.isVisibleToUser } }

    /** Mic (voice note) button ko Send samajh kar kabhi na dabaye. */
    private fun isVoiceButton(n: AccessibilityNodeInfo): Boolean {
        val d = n.contentDescription?.toString()?.lowercase().orEmpty()
        return d.contains("voice") || d.contains("microphone") || d.contains("आवाज")
    }

    private fun findSend(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull { it.isVisibleToUser && !isVoiceButton(it) }?.let { return it }
        // fallback for WhatsApp versions that changed the id: button whose description is exactly "Send"
        for (label in listOf("Send", "भेजें", "भेजो")) {
            root.findAccessibilityNodeInfosByText(label).firstOrNull {
                it.isVisibleToUser && it.contentDescription?.toString()?.trim().equals(label, ignoreCase = true)
            }?.let { return it }
        }
        return null
    }

    private fun tap(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }
}
