package com.badshah.ai.service

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.badshah.ai.core.Assistant

/** WhatsApp (and other chosen apps) auto-read. Only sees what Android exposes in the notification. */
class BadshahNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile var instance: BadshahNotificationListener? = null
        @Volatile var lastReply: Notification.Action? = null
        @Volatile var lastSender: String = ""

        /** Pehle padhe ja chuke messages ki chaabi: wahi message dobara na bole (WhatsApp notification baar-baar repost karta hai). */
        private val seen = object : LinkedHashMap<String, Long>(64, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 80
        }

        /** Har chat ka sabse naya dekha hua message-time: sirf uske baad ke naye messages padhe jaate hain. */
        private val lastTime = object : LinkedHashMap<String, Long>(32, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 60
        }

        // WhatsApp ka apna call-notification text (sirf yahi pattern call maana jata hai, kisi ka "call me" jaisa message nahi)
        private val callRe = Regex(
            "^(incoming|missed|ongoing)\\s+(group\\s+)?(voice|video)?\\s*call|^(इनकमिंग|मिस्ड|मिस)",
            RegexOption.IGNORE_CASE
        )
        private val ignoreCallRe = Regex("^(ongoing|calling|connecting|reconnecting|ringing)|चल रही|कॉल कर रहा", RegexOption.IGNORE_CASE)
        private val missedRe = Regex("missed|मिस", RegexOption.IGNORE_CASE)
        private val countRe = Regex("^\\d+\\s+(new\\s+)?messages?(\\s+from.*)?$", RegexOption.IGNORE_CASE)
    }

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { handle(sbn) } catch (e: Exception) { /* never crash the listener */ }
    }

    private fun isNoise(title: String, text: String): Boolean {
        if (text.equals("Checking for new messages", true)) return true
        if (title.equals("WhatsApp", true) && (countRe.matches(text) || text.contains("new messages", true))) return true
        return false
    }

    private class Msg(val sender: String, val text: String, val time: Long)

    /** MessagingStyle ke saare messages (purane se naya). WhatsApp ek chat ke kai messages ek notification mein jodta hai. */
    @Suppress("DEPRECATION")
    private fun messagesOf(ex: Bundle): List<Msg> {
        val arr = try { ex.getParcelableArray(Notification.EXTRA_MESSAGES) } catch (e: Exception) { null } ?: return emptyList()
        val out = ArrayList<Msg>()
        for (o in arr) {
            val b = o as? Bundle ?: continue
            val txt = b.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) continue
            out.add(Msg(b.getCharSequence("sender")?.toString()?.trim().orEmpty(), txt, b.getLong("time", 0L)))
        }
        return out
    }

    /** Reply button chunna: pehle Android ka "semantic reply" action, nahi to koi bhi jisme RemoteInput ho. */
    private fun replyAction(n: Notification): Notification.Action? {
        val withInput = n.actions?.filter { it.remoteInputs?.isNotEmpty() == true } ?: return null
        if (Build.VERSION.SDK_INT >= 28) {
            withInput.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }?.let { return it }
        }
        return withInput.firstOrNull()
    }

    private fun handle(sbn: StatusBarNotification) {
        Assistant.init(applicationContext)
        val prefs = Assistant.prefs
        val pkg = sbn.packageName
        val watched = prefs.readApps.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (pkg !in watched) return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty()) return

        val isWa = pkg.startsWith("com.whatsapp")
        val owner = prefs.owner

        // ---- WhatsApp call (incoming / missed) ----
        if (isWa && (n.category == Notification.CATEGORY_CALL || callRe.containsMatchIn(rawText))) {
            if (!ignoreCallRe.containsMatchIn(rawText)) handleCall(title, rawText, owner)
            return
        }

        // ---- naye messages nikalo (dobara-dobara wahi message nahi, purane nahi) ----
        val msgs = messagesOf(ex)
        val now = System.currentTimeMillis()
        val convKey = "$pkg|$title"
        val fresh = ArrayList<Msg>()
        if (msgs.isEmpty()) {
            if (rawText.isEmpty() || isNoise(title, rawText)) return
            synchronized(seen) {
                val key = "$convKey|$rawText"
                val prev = seen[key]
                if (prev != null && now - prev < 6000) return
                seen[key] = now
            }
            fresh.add(Msg("", rawText, 0L))
        } else {
            synchronized(seen) {
                val prevT = lastTime[convKey]
                // is chat ka pehla notification (app restart ke baad) = sirf sabse naya message; warna jo pichhli baar ke baad aaye
                val cand = if (prevT == null) msgs.takeLast(1) else msgs.filter { it.time == 0L || it.time > prevT }.takeLast(3)
                for (m in cand) {
                    if (isNoise(title, m.text)) continue
                    val k = "$convKey|${m.time}|${m.text}"
                    val p = seen[k]
                    if (p != null && (m.time > 0 || now - p < 6000)) continue
                    seen[k] = now
                    fresh.add(m)
                }
                val maxT = msgs.maxOf { it.time }
                if (maxT > 0) lastTime[convKey] = maxOf(maxT, prevT ?: 0L)
            }
        }
        if (fresh.isEmpty()) return

        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
        val isGroup = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        // group mein title = group ka naam, bhejne wala alag hota hai
        fresh.forEach { m ->
            val who = if (isGroup && m.sender.isNotBlank()) "${m.sender} ($title)" else title
            Assistant.store.add("notif", "$app • $who", if (prefs.privacyMode) "(privacy mode: hidden)" else m.text)
        }

        val action = replyAction(n)
        if (action != null) { lastReply = action; lastSender = title }

        if (!prefs.autoRead) return
        if (isGroup && !prefs.readGroups) return
        val only = prefs.onlyContacts.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (only.isNotEmpty() && only.none { title.lowercase().contains(it) }) return

        val kind = if (isWa) "WhatsApp message" else "$app notification"
        val lastM = fresh.last()
        val spokenWho = if (isGroup && lastM.sender.isNotBlank()) "${lastM.sender}, $title group mein," else title
        val body = fresh.joinToString(". ") { it.text.take(200) }.take(450)
        val msg = when {
            prefs.privacyMode -> "$owner, $title ka $kind aaya hai."
            fresh.size == 1 -> "$owner, $spokenWho ka $kind aaya hai. Usne likha hai: $body"
            else -> "$owner, $spokenWho ke ${fresh.size} naye ${if (isWa) "WhatsApp messages" else "notifications"} aaye hain: $body"
        }
        if (action != null && !prefs.privacyMode && !isGroup) {
            // read it out, wait 2 seconds, then the mic opens once: speak a reply, or stay silent to skip
            Assistant.announceThenListen(msg)
        } else {
            Assistant.announce(msg)
        }
    }

    private fun handleCall(title: String, text: String, owner: String) {
        val prefs = Assistant.prefs
        val missed = missedRe.containsMatchIn(text)
        val video = text.contains("video", true) || text.contains("वीडियो")
        val key = "call|$title|${if (missed) "m" else "i"}"
        val now = System.currentTimeMillis()
        synchronized(seen) {
            val prev = seen[key]
            if (prev != null && now - prev < 20_000) return      // ring ke dauran WhatsApp notification refresh karta hai
            seen[key] = now
        }
        val kind = if (video) "WhatsApp video call" else "WhatsApp call"
        if (missed) {
            Assistant.store.add("notif", "WhatsApp • $title", "Missed ${if (video) "video " else ""}call")
            if (prefs.announceMissed) Assistant.announce("$owner, $title ka $kind miss ho gaya.")
        } else if (prefs.announceCaller) {
            Assistant.announceCall("$owner, $title ka $kind aa raha hai.")
        }
    }
}
