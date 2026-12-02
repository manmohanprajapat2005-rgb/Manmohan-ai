package com.badshah.ai.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Gemini REST client.
 *
 *  - Key ko clean karta hai (quotes, spaces, "GEMINI_API_KEY=...", zero-width chars hata deta hai).
 *  - Model naam hard-code nahi: key ki apni models list se sabse naya generateContent model chunta hai
 *    (version number parse karke), isliye naye Gemini aate hi apne aap use hote hain.
 *  - [validate] login ke waqt key ko asli request se verify karta hai aur saaf Hindi error deta hai.
 *  - Key kabhi log / UI error mein nahi jaati; sirf "x-goog-api-key" header se jaati hai (URL mein nahi).
 */
object Gemini {

    /** Login / key check ka nateeja. */
    sealed class Check {
        data class Ok(val model: String, val note: String = "") : Check()
        /** Key ya uski permission galat hai: user ko key badalni hogi. */
        data class Bad(val reason: String) : Check()
        /** Key ka qasoor nahi (internet / server): dobara try karna theek hai. */
        data class Retry(val reason: String) : Check()
    }

    private class Resp(val code: Int, val body: String)

    private class ApiError(val status: String, val message: String, val reason: String) {
        val text get() = message.ifBlank { status }
    }

    // ------------------------------------------------------------------ key helpers

    /** Pasted text se asli key nikalta hai. Sirf A-Z a-z 0-9 - _ . rakhta hai. */
    fun cleanKey(raw: String): String {
        var k = raw.trim()
        // "GEMINI_API_KEY=AIza..." ya "?key=AIza..." paste ho gaya ho
        if (k.contains("=")) k = k.substringAfterLast("=")
        if (k.startsWith("Bearer ", ignoreCase = true)) k = k.substring(7)
        return k.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' || it == '.' }
    }

    /** Sirf bahut obvious galti pakadta hai. Asli faisla hamesha Google ka server karta hai. */
    fun keyProblem(raw: String): String? {
        val k = cleanKey(raw)
        return when {
            k.isEmpty() -> "API key khali hai. Google AI Studio se key copy karke paste kijiye."
            k.length < 20 -> "Key bahut chhoti hai. Poori key copy kijiye (aam taur par AIza se shuru hoti hai)."
            else -> null
        }
    }

    // ------------------------------------------------------------------ model ranking

    private val skipWords = listOf(
        "tts", "image", "embedding", "embed", "live", "audio", "robotics", "computer-use", "vision",
        "aqa", "learnlm", "imagen", "veo", "native", "thinking-exp", "gemma"
    )
    private val idRe = Regex("^gemini-(\\d+)(?:\\.(\\d+))?-(flash-lite|flash|pro)(.*)$")

    private class Ranked(val id: String, val major: Int, val minor: Int, val tier: Int, val stable: Boolean)

    private fun rank(id: String): Ranked? {
        val low = id.lowercase()
        if (skipWords.any { low.contains(it) }) return null
        val m = idRe.matchEntire(low) ?: return null
        val tail = m.groupValues[4]
        val tier = when (m.groupValues[3]) { "flash" -> 0; "flash-lite" -> 1; else -> 2 }   // voice ke liye flash sabse achha
        val stable = !(tail.contains("preview") || tail.contains("exp") || Regex("-\\d{2}-\\d{2}$|-\\d{2}-\\d{4}$").containsMatchIn(tail))
        return Ranked(id, m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { "0" }.toInt(), tier, stable)
    }

    /** Sabse naya pehle. Same version par stable > preview, phir flash > flash-lite > pro. */
    internal fun order(available: List<String>): List<String> {
        val ranked = available.mapNotNull { rank(it) }
            .sortedWith(
                compareByDescending<Ranked> { it.major }
                    .thenByDescending { it.minor }
                    .thenByDescending { it.stable }
                    .thenBy { it.tier }
                    .thenBy { it.id.length }
            ).map { it.id }
        // "-latest" alias (jaise gemini-flash-latest) aakhir mein safety-net ke taur par
        val aliases = available.filter { it.endsWith("-latest") && skipWords.none { w -> it.contains(w) } && it !in ranked }
        return (ranked + aliases).distinct()
    }

    // ------------------------------------------------------------------ cached model list

    private class Cache(val key: String, val models: List<String>, val at: Long)
    @Volatile private var cache: Cache? = null
    @Volatile private var working: String? = null
    private const val CACHE_MS = 6 * 60 * 60 * 1000L

    private sealed class Models {
        class Found(val list: List<String>) : Models()
        class Failed(val check: Check) : Models()
    }

    private fun models(key: String, force: Boolean): Models {
        val c = cache
        if (!force && c != null && c.key == key && System.currentTimeMillis() - c.at < CACHE_MS && c.models.isNotEmpty()) {
            return Models.Found(c.models)
        }
        val r = try {
            http("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000", key, null, 15000)
        } catch (e: Exception) {
            return Models.Failed(Check.Retry(netMessage(e)))
        }
        if (r.code !in 200..299) return Models.Failed(classify(r))
        val out = LinkedHashSet<String>()
        try {
            val arr = JSONObject(r.body).optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                val ok = (0 until methods.length()).any { methods.optString(it).equals("generateContent", true) }
                if (!ok) continue
                val id = item.optString("name").removePrefix("models/").trim()
                if (id.startsWith("gemini-")) out.add(id)
            }
        } catch (e: Exception) {
            return Models.Failed(Check.Retry("Google ka jawab samajh nahi aaya. Thodi der baad dobara try kijiye."))
        }
        val ordered = order(out.toList())
        if (ordered.isEmpty()) {
            return Models.Failed(Check.Bad("Is key se koi Gemini text model nahi mila. AI Studio mein nayi key banakar try kijiye."))
        }
        cache = Cache(key, ordered, System.currentTimeMillis())
        return Models.Found(ordered)
    }

    // ------------------------------------------------------------------ login: verify

    /**
     * Blocking: background thread se bulayein. Key ko (1) model list se, phir (2) ek chhoti generate request se verify karta hai.
     * 429 (limit) ko "key sahi hai" maana jata hai, kyunki Google ne key pehchaan li.
     */
    fun validate(rawKey: String): Check {
        keyProblem(rawKey)?.let { return Check.Bad(it) }
        val key = cleanKey(rawKey)
        val list = when (val m = models(key, force = true)) {
            is Models.Found -> m.list
            is Models.Failed -> return m.check
        }
        var limited: String? = null
        var badWhy: Check.Bad? = null
        var lastWhy = "Koi model jawab nahi de paaya."
        val probe = buildContents(emptyList(), "Reply with the single word: OK")
        for (model in list.take(6)) {
            val r = try {
                generate(key, model, probe, "Reply briefly.", 20000)
            } catch (e: Exception) {
                return Check.Retry(netMessage(e))
            }
            when {
                r.code in 200..299 -> { working = model; return Check.Ok(model) }
                r.code == 429 -> { limited = limited ?: model; lastWhy = "Request limit poori hai." }
                r.code in 500..599 -> return Check.Retry("Google ka server abhi busy hai (HTTP ${r.code}). Thodi der baad try kijiye.")
                else -> {
                    val c = classify(r)
                    // Key hi invalid ho to turant reject. Baaki (project / model level) errors par agla model try karo,
                    // kyunki model list pehle hi pass ho chuki hai yaani Google ne key pehchaan li.
                    if (c is Check.Bad && errorOf(r.body).reason == "API_KEY_INVALID") return c
                    if (c is Check.Bad && badWhy == null) badWhy = c
                    lastWhy = errorOf(r.body).text.ifBlank { "HTTP ${r.code}" }.take(140)
                }
            }
        }
        if (limited != null) {
            working = limited
            return Check.Ok(limited, "Key sahi hai, par abhi Google ki free limit poori hai. Thodi der mein chalne lagega.")
        }
        return badWhy ?: Check.Bad("Key mili par koi model chal nahi paaya ($lastWhy)")
    }

    // ------------------------------------------------------------------ ask

    fun ask(rawKey: String, history: List<Pair<Boolean, String>>, question: String, system: String): String {
        keyProblem(rawKey)?.let { return "$it Settings mein key update kijiye." }
        val key = cleanKey(rawKey)

        var list = when (val m = models(key, force = false)) {
            is Models.Found -> m.list
            is Models.Failed -> return failText(m.check)
        }
        val contents = buildContents(history, question)
        var refreshed = false
        var last = "Gemini se jawab nahi mila."

        while (true) {
            val tryOrder = buildList {
                working?.takeIf { it in list }?.let { add(it) }
                list.forEach { if (it !in this) add(it) }
            }.take(6)
            var staleList = false
            for (model in tryOrder) {
                val r = try {
                    generate(key, model, contents, system, 30000)
                } catch (e: Exception) {
                    last = netMessage(e); continue
                }
                if (r.code in 200..299) {
                    val answer = parse(r.body)
                    if (answer != null) { working = model; return answer }
                    last = blockedText(r.body) ?: "Gemini ne jawab nahi diya (khali response)."
                    continue
                }
                if (isKeyLevel(r)) { cache = null; return failText(classify(r)) }
                when (r.code) {
                    404 -> { staleList = true; if (working == model) working = null; last = "Model ($model) ab available nahi hai; doosra try kar raha hoon." }
                    429 -> last = "Gemini ki request limit abhi poori hai. Thodi der baad try kijiye."
                    in 500..599 -> last = "Google ka server abhi busy hai. Dobara try kijiye."
                    else -> last = "Gemini error ${r.code}: ${errorOf(r.body).text.take(140)}"
                }
            }
            // Model list purani ho gayi thi (model hata diya gaya): ek baar taaza list lekar dobara
            if (staleList && !refreshed) {
                refreshed = true
                when (val m = models(key, force = true)) {
                    is Models.Found -> { list = m.list; continue }
                    is Models.Failed -> return failText(m.check)
                }
            }
            return last
        }
    }

    // ------------------------------------------------------------------ http

    private fun http(url: String, key: String, body: String?, readMs: Int): Resp {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = readMs
            conn.setRequestProperty("x-goog-api-key", key)
            conn.setRequestProperty("Accept", "application/json")
            if (body == null) {
                conn.requestMethod = "GET"
            } else {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val txt = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Resp(code, txt)
        } finally {
            conn.disconnect()
        }
    }

    private fun generate(key: String, model: String, contents: JSONArray, system: String, readMs: Int): Resp {
        val safe = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
        return http("https://generativelanguage.googleapis.com/v1beta/models/$safe:generateContent", key, body.toString(), readMs)
    }

    private fun buildContents(history: List<Pair<Boolean, String>>, question: String): JSONArray {
        val turns = ArrayList<Pair<String, String>>()
        fun add(role: String, text: String) {
            if (text.isBlank()) return
            if (turns.isNotEmpty() && turns.last().first == role) {
                turns[turns.lastIndex] = role to (turns.last().second + "\n" + text)
            } else turns.add(role to text)
        }
        history.forEach { (user, t) -> add(if (user) "user" else "model", t.take(800)) }
        while (turns.isNotEmpty() && turns.first().first != "user") turns.removeAt(0)
        add("user", question)
        val arr = JSONArray()
        turns.forEach { (role, text) ->
            arr.put(JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text))))
        }
        return arr
    }

    private fun parse(body: String): String? = try {
        val parts = JSONObject(body).optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.optBoolean("thought", false)) continue
            sb.append(p.optString("text", ""))
        }
        sb.toString().trim().ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    private fun blockedText(body: String): String? = try {
        val o = JSONObject(body)
        val br = o.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        val fr = o.optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason").orEmpty()
        if (br.isNotEmpty() || fr == "SAFETY" || fr == "PROHIBITED_CONTENT") "Gemini ne is sawal ka jawab dene se mana kar diya (safety filter)." else null
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------ errors

    private fun errorOf(body: String): ApiError = try {
        val e = JSONObject(body).optJSONObject("error")
        var reason = ""
        val details = e?.optJSONArray("details")
        if (details != null) for (i in 0 until details.length()) {
            val r = details.optJSONObject(i)?.optString("reason").orEmpty()
            if (r.isNotEmpty()) { reason = r; break }
        }
        ApiError(e?.optString("status").orEmpty(), e?.optString("message").orEmpty().take(200), reason)
    } catch (_: Exception) {
        ApiError("", body.take(140), "")
    }

    /** Kya ye error key / project ki hai (model ki nahi)? */
    private fun isKeyLevel(r: Resp): Boolean {
        if (r.code == 401 || r.code == 403) return true
        if (r.code == 400) {
            val e = errorOf(r.body)
            return e.reason == "API_KEY_INVALID" || e.message.contains("API key", ignoreCase = true)
        }
        return false
    }

    private fun classify(r: Resp): Check {
        val e = errorOf(r.body)
        val msg = e.message.lowercase()
        return when {
            e.reason == "API_KEY_INVALID" || msg.contains("api key not valid") || msg.contains("api key expired") ||
                (r.code == 400 && msg.contains("api key")) ->
                Check.Bad("Ye API key galat ya expire hai. AI Studio (aistudio.google.com/apikey) se nayi key copy karke paste kijiye.")
            e.reason == "SERVICE_DISABLED" || msg.contains("has not been used") || msg.contains("is disabled") ->
                Check.Bad("Is key ke project mein Generative Language API band hai. AI Studio se nayi key banayiye (wo apne aap enable hoti hai).")
            e.reason.startsWith("API_KEY_") && e.reason != "API_KEY_INVALID" || msg.contains("restriction") || msg.contains("referer") || msg.contains("blocked") ->
                Check.Bad("Is key par restriction lagi hai (app / website / API restriction). AI Studio mein bina restriction wali key banayiye.")
            msg.contains("leaked") ->
                Check.Bad("Google ne is key ko leaked mark kar diya hai. Nayi key banayiye.")
            msg.contains("location") || msg.contains("not supported in your") ->
                Check.Bad("Gemini API aapke region mein is key se available nahi hai.")
            r.code == 401 || r.code == 403 ->
                Check.Bad("Google ne key accept nahi ki (permission). Nayi AI Studio key try kijiye.")
            r.code == 429 -> Check.Retry("Google ki request limit abhi poori hai. Thodi der baad try kijiye.")
            r.code in 500..599 -> Check.Retry("Google ka server abhi busy hai (HTTP ${r.code}). Thodi der baad try kijiye.")
            r.code == -1 -> Check.Retry("Internet nahi mila.")
            else -> Check.Retry("Gemini error ${r.code}: ${e.text.take(120)}")
        }
    }

    private fun failText(c: Check): String = when (c) {
        is Check.Bad -> c.reason + " (Settings mein key badal sakte hain.)"
        is Check.Retry -> c.reason
        is Check.Ok -> c.note
    }

    private fun netMessage(e: Exception): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException -> "Internet nahi mila. Wi-Fi / mobile data check kijiye."
        is java.net.SocketTimeoutException -> "Internet bahut slow hai (time out). Dobara try kijiye."
        is javax.net.ssl.SSLException -> "Secure connection fail hua. Phone ka date/time aur internet check kijiye."
        else -> "Connection mein dikkat (${e.javaClass.simpleName})."
    }
}
