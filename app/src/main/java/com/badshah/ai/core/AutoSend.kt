package com.badshah.ai.core

import com.badshah.ai.service.BadshahAccessibilityService

/**
 * "Turant bhejo": WhatsApp chat text ke saath kholne ke baad Accessibility service WhatsApp ka Send button dabati hai.
 * Android mein kisi doosre app ka Send dabane ka yahi ek legal tareeka hai.
 *
 * Service har 350 ms WhatsApp ki screen dekhti hai (sirf jab AutoSend armed ho), isliye chat dheere khule tab bhi send ho jata hai.
 */
object AutoSend {
    private const val WINDOW_MS = 20_000L

    @Volatile private var armedAt = 0L
    @Volatile private var target = ""
    @Volatile private var done = false

    private val timeout = Runnable {
        if (!done && armedAt != 0L) {
            armedAt = 0L
            Assistant.announce("Message likh diya hai par Send button nahi mila. Aap Send dabaiye.")
        }
    }

    fun serviceReady() = BadshahAccessibilityService.instance != null

    fun arm(name: String): Boolean {
        val svc = BadshahAccessibilityService.instance
        if (!Assistant.prefs.autoSendWa || svc == null) return false
        target = name
        done = false
        armedAt = System.currentTimeMillis()
        Assistant.main.removeCallbacks(timeout)
        Assistant.main.postDelayed(timeout, WINDOW_MS)
        svc.startSendPolling()
        return true
    }

    fun isArmed() = !done && armedAt != 0L && System.currentTimeMillis() - armedAt < WINDOW_MS

    /** Called by the accessibility service right after it tapped Send. */
    fun sent() {
        if (done) return
        done = true
        armedAt = 0L
        Assistant.main.removeCallbacks(timeout)
        Assistant.announce("$target ko message bhej diya.")
    }

    /** Chat khuli hi nahi (jaise number WhatsApp par nahi hai). Galat jagah "Send" na dabe isliye yahin ruk jata hai. */
    fun failed(reason: String) {
        if (done) return
        done = true
        armedAt = 0L
        Assistant.main.removeCallbacks(timeout)
        Assistant.announce("$target ko message nahi bhej paaya. $reason")
    }
}
