package com.badshah.ai.data

import android.content.Context
import android.content.SharedPreferences
import kotlin.reflect.KProperty

class PrefDelegate<T>(private val sp: SharedPreferences, private val key: String, private val def: T) {
    @Suppress("UNCHECKED_CAST")
    operator fun getValue(thisRef: Any?, p: KProperty<*>): T = when (def) {
        is Boolean -> sp.getBoolean(key, def) as T
        is Float -> sp.getFloat(key, def) as T
        is String -> (sp.getString(key, def) ?: def) as T
        else -> def
    }

    operator fun setValue(thisRef: Any?, p: KProperty<*>, v: T) {
        val e = sp.edit()
        when (v) {
            is Boolean -> e.putBoolean(key, v)
            is Float -> e.putFloat(key, v)
            is String -> e.putString(key, v)
            else -> {}
        }
        e.apply()
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("badshah_prefs", Context.MODE_PRIVATE)

    var owner by PrefDelegate(sp, "owner", "Sir")
    var lang by PrefDelegate(sp, "lang", "hi-IN")
    var countryCode by PrefDelegate(sp, "cc", "91")

    // Voice
    var speakReplies by PrefDelegate(sp, "speakReplies", true)
    var ttsRate by PrefDelegate(sp, "ttsRate", 1.0f)
    var ttsVolume by PrefDelegate(sp, "ttsVolume", 1.0f)
    var wakeWord by PrefDelegate(sp, "wakeWord", true)
    var floatingOrb by PrefDelegate(sp, "floatingOrb", true)

    // Notifications / WhatsApp
    var autoRead by PrefDelegate(sp, "autoRead", true)
    var readGroups by PrefDelegate(sp, "readGroups", false)
    var privacyMode by PrefDelegate(sp, "privacyMode", false)
    var silentMode by PrefDelegate(sp, "silentMode", false)
    var onlyContacts by PrefDelegate(sp, "onlyContacts", "")
    var readApps by PrefDelegate(sp, "readApps", "com.whatsapp,com.whatsapp.w4b")

    // Busy mode / receptionist
    var busyMode by PrefDelegate(sp, "busyMode", false)
    var busySms by PrefDelegate(sp, "busySms", false)
    var busySmsText by PrefDelegate(
        sp, "busySmsText",
        "Namaste! Main abhi busy hoon. Zaroori ho to message chhod dijiye, main jaldi wapas contact karunga. - BADSHAH AI"
    )

    // Male voice
    var ttsPitch by PrefDelegate(sp, "ttsPitch", 0.85f)
    var voiceName by PrefDelegate(sp, "voiceName", "")

    // Calls
    var announceCaller by PrefDelegate(sp, "announceCaller", true)
    var callSim by PrefDelegate(sp, "callSim", "1")
    var announceMissed by PrefDelegate(sp, "announceMissed", true)
    // Call uthana band: Badshah kabhi call receive nahi karta. Miss hone par sirf caller ko SMS (optional) + aapko notification.
    var missedCallSms by PrefDelegate(sp, "missedCallSms", false)
    var missedCallSmsText by PrefDelegate(
        sp, "missedCallSmsText",
        "Namaste! Manmohan sir abhi call nahi utha paaye. Kripya WhatsApp par apna voice message bhej dijiye, wo jaldi sunenge. - BADSHAH AI"
    )

    // Automation
    var batteryAlerts by PrefDelegate(sp, "batteryAlerts", true)
    var autoSendWa by PrefDelegate(sp, "autoSendWa", true)
    var confirmReply by PrefDelegate(sp, "confirmReply", false)

    // ---- Login (naam + Gemini API key) ----
    /** Login tabhi true hota hai jab key Google ne verify kar li ho. */
    var loggedIn by PrefDelegate(sp, "loggedIn", false)
    /** Verify hua model (sirf dikhane ke liye; asli model har baar key ki list se chuna jata hai). */
    var keyModel by PrefDelegate(sp, "keyModel", "")

    /** Gemini API key Keystore se encrypt hokar save hoti hai. */
    var geminiKey: String
        get() = SecureBox.open(sp.getString("geminiKeyEnc", "") ?: "").ifEmpty {
            // v1.2 se upgrade: purani plain key padh lo
            sp.getString("geminiKey", "") ?: ""
        }
        set(v) {
            sp.edit().putString("geminiKeyEnc", SecureBox.seal(v)).remove("geminiKey").apply()
        }

    // ---- Multi-provider AI credentials ----
    var aiProvider by PrefDelegate(sp, "aiProvider", "gemini")
    var aiModel by PrefDelegate(sp, "aiModel", "")

    private fun secureValue(key: String): String = SecureBox.open(sp.getString("${key}Enc", "") ?: "").ifEmpty {
        sp.getString(key, "") ?: ""
    }
    private fun setSecureValue(key: String, value: String) {
        sp.edit().putString("${key}Enc", SecureBox.seal(value)).remove(key).apply()
    }
    var openAiKey: String
        get() = secureValue("openAiKey")
        set(v) = setSecureValue("openAiKey", v)
    var openRouterKey: String
        get() = secureValue("openRouterKey")
        set(v) = setSecureValue("openRouterKey", v)
    var groqKey: String
        get() = secureValue("groqKey")
        set(v) = setSecureValue("groqKey", v)
    var mistralKey: String
        get() = secureValue("mistralKey")
        set(v) = setSecureValue("mistralKey", v)
    var deepSeekKey: String
        get() = secureValue("deepSeekKey")
        set(v) = setSecureValue("deepSeekKey", v)
    var cerebrasKey: String
        get() = secureValue("cerebrasKey")
        set(v) = setSecureValue("cerebrasKey", v)
    var togetherKey: String
        get() = secureValue("togetherKey")
        set(v) = setSecureValue("togetherKey", v)
    var nvidiaKey: String
        get() = secureValue("nvidiaKey")
        set(v) = setSecureValue("nvidiaKey", v)

    fun keyFor(provider: String): String = when (provider.lowercase()) {
        "gemini" -> geminiKey
        "openai" -> openAiKey
        "openrouter" -> openRouterKey
        "groq" -> groqKey
        "mistral" -> mistralKey
        "deepseek" -> deepSeekKey
        "cerebras" -> cerebrasKey
        "together" -> togetherKey
        "nvidia" -> nvidiaKey
        else -> ""
    }
    fun saveKeyFor(provider: String, value: String) {
        when (provider.lowercase()) {
            "gemini" -> geminiKey = value
            "openai" -> openAiKey = value
            "openrouter" -> openRouterKey = value
            "groq" -> groqKey = value
            "mistral" -> mistralKey = value
            "deepseek" -> deepSeekKey = value
            "cerebras" -> cerebrasKey = value
            "together" -> togetherKey = value
            "nvidia" -> nvidiaKey = value
        }
    }

    // ---- Music ----
    /** Phone mein gaana na mile to kahan bajayein: "youtube" ya "spotify". */
    var musicFallback by PrefDelegate(sp, "musicFallback", "youtube")

    fun logout() {
        loggedIn = false
        keyModel = ""
        geminiKey = ""
        openAiKey = ""; openRouterKey = ""; groqKey = ""; mistralKey = ""
        deepSeekKey = ""; cerebrasKey = ""; togetherKey = ""; nvidiaKey = ""
        aiModel = ""
    }
}
