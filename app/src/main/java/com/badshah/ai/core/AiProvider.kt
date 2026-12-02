
package com.badshah.ai.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Provider adapters. Keys are sent only in HTTPS authorization headers. */
object AiProvider {

    data class Provider(
        val id: String,
        val label: String,
        val baseUrl: String,
        val defaultModel: String
    )

    sealed class Check {
        data class Ok(val model: String, val note: String = "") : Check()
        data class Bad(val reason: String) : Check()
        data class Retry(val reason: String) : Check()
    }

    val providers = listOf(
        Provider("gemini", "Google Gemini", "", ""),
        Provider("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        Provider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Provider("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest"),
        Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama3.1-8b"),
        Provider("together", "Together AI", "https://api.together.xyz/v1", "meta-llama/Meta-Llama-3.1-8B-Instruct-Turbo"),
        Provider("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "meta/llama-3.1-8b-instruct")
    )

    fun provider(id: String): Provider {
        return providers.firstOrNull { it.id == id.lowercase() }
            ?: providers.first()
    }

    fun cleanKey(raw: String): String {
        var value = raw.trim()

        if (value.contains("=")) {
            value = value.substringAfterLast("=")
        }

        if (value.startsWith("Bearer ", true)) {
            value = value.substring(7)
        }

        return value.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
    }

    fun keyProblem(id: String, raw: String): String? {
        val key = cleanKey(raw)

        return when {
            key.isBlank() ->
                "API key khali hai. Provider dashboard se key paste kijiye."

            key.length < 12 ->
                "API key bahut chhoti lag rahi hai. Puri key paste kijiye."

            id == "gemini" ->
                Gemini.keyProblem(key)

            else -> null
        }
    }

    fun validate(
        id: String,
        rawKey: String,
        requestedModel: String = ""
    ): Check {

        val key = cleanKey(rawKey)

        keyProblem(id, key)?.let {
            return Check.Bad(it)
        }

        if (id == "gemini") {
            return when (val result = Gemini.validate(key)) {
                is Gemini.Check.Ok ->
                    Check.Ok(result.model, result.note)

                is Gemini.Check.Bad ->
                    Check.Bad(result.reason)

                is Gemini.Check.Retry ->
                    Check.Retry(result.reason)
            }
        }

        val p = provider(id)
        val model = requestedModel.trim().ifBlank { p.defaultModel }

        return try {
            val body = JSONObject()
                .put("model", model)
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", "Reply only: OK")
                    )
                )
                .put("max_tokens", 8)

            val conn = (
                URL("${p.baseUrl}/chat/completions")
                    .openConnection() as HttpURLConnection
                ).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true

                    setRequestProperty("Authorization", "Bearer $key")
                    setRequestProperty("Content-Type", "application/json")
                }

            conn.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode

            val stream = if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }

            val response = stream
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()

            conn.disconnect()

            if (code in 200..299) {
                Check.Ok(model, "Provider connection verified.")
            } else {
                val message = try {
                    JSONObject(response)
                        .optJSONObject("error")
                        ?.optString("message")
                        ?: response.take(220)
                } catch (_: Exception) {
                    response.take(220)
                }

                when (code) {
                    401, 403 ->
                        Check.Bad("Key ya provider permission reject hui: $message")

                    400, 404 ->
                        Check.Bad("Model ID ya request galat hai: $message")

                    else ->
                        Check.Retry("Provider error ($code): $message")
                }
            }

        } catch (e: Exception) {
            Check.Retry(
                "Network error (${e.javaClass.simpleName}). Internet check karke dobara try karein."
            )
        }
    }

    fun ask(
        id: String,
        key: String,
        modelOverride: String,
        history: List<Pair<Boolean, String>>,
        prompt: String,
        system: String
    ): String {

        if (id == "gemini") {
            return Gemini.ask(key, history, prompt, system)
        }

        val p = provider(id)
        val model = modelOverride.trim().ifBlank { p.defaultModel }

        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "system")
                    .put("content", system)
            )

        history.takeLast(10).forEach { (isUser, text) ->
            messages.put(
                JSONObject()
                    .put(
                        "role",
                        if (isUser) "user" else "assistant"
                    )
                    .put("content", text)
            )
        }

        messages.put(
            JSONObject()
                .put("role", "user")
                .put("content", prompt)
        )

        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.6)
            .put("max_tokens", 450)

        val conn = (
            URL("${p.baseUrl}/chat/completions")
                .openConnection() as HttpURLConnection
            ).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 45000
                doOutput = true

                setRequestProperty(
                    "Authorization",
                    "Bearer ${cleanKey(key)}"
                )
                setRequestProperty("Content-Type", "application/json")
            }

        conn.outputStream.use {
            it.write(payload.toString().toByteArray(Charsets.UTF_8))
        }

        val code = conn.responseCode

        val stream = if (code in 200..299) {
            conn.inputStream
        } else {
            conn.errorStream
        }

        val response = stream
            ?.bufferedReader()
            ?.use { it.readText() }
            .orEmpty()

        conn.disconnect()

        if (code !in 200..299) {
            throw IllegalStateException(
                "${p.label} API error ($code): ${response.take(240)}"
            )
        }

        val content = JSONObject(response)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()

        // FIX: Explicit return required for block-bodied Kotlin function.
        return content.ifBlank {
            "Provider se khaali jawab mila. Model ID check kijiye."
        }
    }
}
