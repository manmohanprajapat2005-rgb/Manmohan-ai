
package com.badshah.ai.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import org.vosk.android.RecognitionListener as VoskListener

/**
 * Offline "Hey Badshah" detector.
 * Uses Vosk small Hindi model.
 * Model is downloaded once on first use.
 */
object WakeWord {

    private const val MODEL = "vosk-model-small-hi-0.22"

    private const val MODEL_URL =
        "https://alphacephei.com/vosk/models/$MODEL.zip"

    // Compose observable status.
    // Private setter prevents external direct modification.
    var status by mutableStateOf("")
        private set

    @Volatile
    var installing = false

    @Volatile
    private var starting = false

    @Volatile
    private var wanted = false

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var svc: SpeechService? = null

    private var lastFire = 0L

    private val re = Regex("बाद\\s*(शा|सा)")

    /**
     * IMPORTANT:
     * Do not name this function setStatus().
     * Kotlin generates setStatus() automatically
     * for the status property.
     */
    fun updateStatus(s: String) {
        Assistant.main.post {
            status = s
        }
    }

    private fun modelDir(ctx: Context): File {
        return File(ctx.filesDir, "vosk/$MODEL")
    }

    fun isInstalled(ctx: Context): Boolean {
        return File(modelDir(ctx), "am").exists()
    }

    /**
     * Blocking operation.
     * Call from a background thread.
     */
    fun install(
        ctx: Context,
        progress: (String) -> Unit
    ): Boolean {

        return try {

            val root = File(ctx.filesDir, "vosk")
            root.mkdirs()

            val zip = File(ctx.cacheDir, "vosk-hi.zip")

            val connection =
                URL(MODEL_URL).openConnection() as HttpURLConnection

            connection.connectTimeout = 15000
            connection.readTimeout = 30000

            val total = connection.contentLength

            connection.inputStream.use { input ->

                zip.outputStream().use { output ->

                    val buffer = ByteArray(65536)

                    var done = 0L
                    var lastStep = -1

                    while (true) {

                        val count = input.read(buffer)

                        if (count <= 0) break

                        output.write(buffer, 0, count)

                        done += count

                        if (total > 0) {

                            val step =
                                (done * 10 / total).toInt()

                            if (step != lastStep) {

                                lastStep = step

                                progress(
                                    "Wake model download: ${step * 10}%"
                                )
                            }
                        }
                    }
                }
            }

            connection.disconnect()

            progress("Wake model unzip ho raha hai…")

            val rootPath = root.canonicalPath

            ZipInputStream(zip.inputStream()).use { input ->

                var entry = input.nextEntry

                while (entry != null) {

                    val file = File(root, entry.name)
                    val canonicalPath = file.canonicalPath

                    // Prevent ZIP path traversal.
                    if (
                        !canonicalPath.startsWith(
                            rootPath + File.separator
                        ) &&
                        canonicalPath != rootPath
                    ) {
                        throw SecurityException("Invalid ZIP entry")
                    }

                    if (entry.isDirectory) {

                        file.mkdirs()

                    } else {

                        file.parentFile?.mkdirs()

                        file.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    input.closeEntry()
                    entry = input.nextEntry
                }
            }

            zip.delete()

            isInstalled(ctx)

        } catch (e: Exception) {

            updateStatus(
                "Wake model installation failed: ${e.message}"
            )

            false
        }
    }

    /**
     * Starts continuous offline wake-word listening.
     */
    fun start(
        ctx: Context,
        onHeard: () -> Unit
    ) {

        if (svc != null || starting) return

        if (!isInstalled(ctx)) {
            updateStatus("Wake model installed nahi hai.")
            return
        }

        starting = true
        wanted = true

        thread(name = "wake-start") {

            try {

                val appContext = ctx.applicationContext

                val m = model
                    ?: Model(
                        modelDir(appContext).absolutePath
                    ).also {
                        model = it
                    }

                val rec = recognizer
                    ?: Recognizer(m, 16000.0f).also {
                        recognizer = it
                    }

                rec.reset()

                val speechService =
                    SpeechService(rec, 16000.0f)

                speechService.startListening(
                    object : VoskListener {

                        override fun onPartialResult(
                            hypothesis: String?
                        ) {
                            heard(
                                hypothesis,
                                "partial",
                                onHeard
                            )
                        }

                        override fun onResult(
                            hypothesis: String?
                        ) {
                            heard(
                                hypothesis,
                                "text",
                                onHeard
                            )
                        }

                        override fun onFinalResult(
                            hypothesis: String?
                        ) {
                        }

                        override fun onError(
                            exception: Exception?
                        ) {
                            updateStatus(
                                "Wake error: ${exception?.message}"
                            )
                        }

                        override fun onTimeout() {
                        }
                    }
                )

                if (!wanted) {

                    try {
                        speechService.stop()
                    } catch (_: Exception) {
                    }

                    try {
                        speechService.shutdown()
                    } catch (_: Exception) {
                    }

                } else {

                    svc = speechService

                    updateStatus(
                        "Wake word ON: \"Hey Badshah\" sun raha hoon (offline)"
                    )
                }

            } catch (e: Exception) {

                updateStatus(
                    "Wake word start nahi hua: ${e.message}"
                )

            } finally {

                starting = false
            }
        }
    }

    /**
     * Checks Vosk recognition results for wake phrase.
     */
    private fun heard(
        hypothesis: String?,
        key: String,
        callback: () -> Unit
    ) {

        if (hypothesis == null) return

        val recognizedText = try {

            JSONObject(hypothesis).optString(key)

        } catch (_: Exception) {

            ""
        }

        if (
            recognizedText.isNotEmpty() &&
            re.containsMatchIn(recognizedText)
        ) {

            val now = System.currentTimeMillis()

            if (now - lastFire > 3000) {

                lastFire = now

                Assistant.main.post {
                    callback()
                }
            }
        }
    }

    /**
     * Releases microphone and stops listening.
     */
    fun pause() {

        wanted = false

        val speechService = svc
        svc = null

        if (speechService != null) {

            try {
                speechService.stop()
            } catch (_: Exception) {
            }

            try {
                speechService.shutdown()
            } catch (_: Exception) {
            }
        }

        updateStatus("Wake word OFF")
    }
}
