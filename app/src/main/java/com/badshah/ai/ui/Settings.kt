package com.badshah.ai.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badshah.ai.core.Actions
import com.badshah.ai.core.Assistant
import com.badshah.ai.service.AssistantService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SwitchRow(label: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (sub != null) Text(sub, fontSize = 12.sp, color = BColors.Soft)
        }
        Switch(checked = value, onCheckedChange = onChange, colors = switchColors())
    }
}

@Composable
fun BoolPref(label: String, sub: String? = null, get: () -> Boolean, set: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(get()) }
    SwitchRow(label, sub, v) { v = it; set(it) }
}

@Composable
fun TextPref(label: String, get: () -> String, set: (String) -> Unit, secret: Boolean = false) {
    var v by remember { mutableStateOf(get()) }
    OutlinedTextField(
        value = v, onValueChange = { v = it; set(it) }, label = { Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = glassFieldColors()
    )
}

@Composable
fun SliderPref(label: String, get: () -> Float, set: (Float) -> Unit) {
    var v by remember { mutableStateOf(get()) }
    Text("$label: ${"%.1f".format(v)}", fontSize = 13.sp)
    Slider(value = v, onValueChange = { v = it; set(it) }, valueRange = 0.5f..1.5f)
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).glass(26.dp).padding(16.dp)) {
        Text(title, fontWeight = FontWeight.Bold, color = BColors.Saffron)
        content()
    }
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit) {
    GlassButton(text, Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick)
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val p = Assistant.prefs
    val refreshTick = Assistant.tick // observes provider/account changes persisted in SharedPreferences
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Assistant.tick++ }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Assistant.tick++ }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { Assistant.screen = "home" }) { Text("← Back") }
            Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Section("Aap aur awaaz") {
            TextPref("Aapka naam / title (assistant isse bulayega)", { p.owner }, { p.owner = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bolne ki bhasha: ", fontSize = 14.sp)
                var hi by remember { mutableStateOf(p.lang == "hi-IN") }
                TextButton(onClick = { hi = true; p.lang = "hi-IN" }) { Text(if (hi) "● Hindi/Hinglish" else "Hindi/Hinglish") }
                TextButton(onClick = { hi = false; p.lang = "en-IN" }) { Text(if (!hi) "● English" else "English") }
            }
            BoolPref("Voice replies", "Command ka jawab bolkar sunana", { p.speakReplies }, { p.speakReplies = it })
            SliderPref("Bolne ki speed", { p.ttsRate }, { p.ttsRate = it })
            SliderPref("Announcement volume", { p.ttsVolume }, { p.ttsVolume = it })
            SliderPref("Awaaz ki gehrai (kam = bhaari / male)", { p.ttsPitch }, { p.ttsPitch = it })
            var vname by remember { mutableStateOf(p.voiceName.ifBlank { "Auto (male chunega)" }) }
            Text("Voice: $vname", fontSize = 12.sp, color = BColors.Soft)
            ActionButton("🔊 Agli male voice try karo") { vname = Assistant.voice.nextVoiceSample() }
            TextPref("Country code (WhatsApp ke liye)", { p.countryCode }, { p.countryCode = it })
        }

        Section("Hey Badshah + floating orb") {
            BoolPref("Wake word \"Hey Badshah\"", "Service ON ho tab chalta hai. Pehli baar ~40 MB Hindi model download hota hai (internet), phir offline aur bina beep ke.",
                { p.wakeWord }, { v -> p.wakeWord = v; if (AssistantService.running) { if (v) Assistant.startWake() else Assistant.stopWake() } })
            BoolPref("Floating orb", "Dusre apps ke upar. Tap: app, long-press: listen, drag: move, double-tap: hide.",
                { p.floatingOrb }, { v -> p.floatingOrb = v; AssistantService.refreshOrb() })
        }

        Section("WhatsApp / notifications auto-read") {
            BoolPref("Auto read ON", "Message padhne ke 2 second baad mic khulta hai; reply boliye ya chup rahiye", { p.autoRead }, { p.autoRead = it })
            BoolPref("Reply bhejne se pehle poochho", "OFF = jo bologe turant bhej dega", { p.confirmReply }, { p.confirmReply = it })
            BoolPref("WhatsApp message turant bhejo", "Accessibility ON honi chahiye; Send button khud dabata hai", { p.autoSendWa }, { p.autoSendWa = it })
            BoolPref("Battery alerts (low / full)", "20%, 10%, 5% par aur full hone par khud bolega (service ON ho tab)", { p.batteryAlerts }, { p.batteryAlerts = it })
            BoolPref("Group messages bhi padho", null, { p.readGroups }, { p.readGroups = it })
            BoolPref("Privacy mode", "Sirf sender ka naam bolega, message nahi (aur save bhi nahi hoga)", { p.privacyMode }, { p.privacyMode = it })
            BoolPref("Silent mode", "Announcement band, par history mein save hota rahega", { p.silentMode }, { p.silentMode = it })
            TextPref("Sirf in contacts ke messages (comma se, khali = sab)", { p.onlyContacts }, { p.onlyContacts = it })
            TextPref("Apps (package names, comma se)", { p.readApps }, { p.readApps = it })
            ActionButton("Notification access settings") { Actions.settings(ctx, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        }

        Section("Calls: caller ka naam + missed call") {
            BoolPref("Caller ka naam bolo", "Incoming call par naam (ya number) bolega. Badshah kabhi call utha ya kaat nahi sakta.", { p.announceCaller }, { p.announceCaller = it })
            BoolPref("Missed call batao", "Call miss hone par bolega aur History mein save karega", { p.announceMissed }, { p.announceMissed = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Call kaunsi SIM se: ", fontSize = 14.sp)
                var sim by remember { mutableStateOf(p.callSim) }
                TextButton(onClick = { sim = "1"; p.callSim = "1" }) { Text(if (sim == "1") "● SIM 1" else "SIM 1") }
                TextButton(onClick = { sim = "2"; p.callSim = "2" }) { Text(if (sim == "2") "● SIM 2" else "SIM 2") }
            }
            BoolPref("Miss call par caller ko SMS bhejo", "Caller ko SMS jayega ki WhatsApp par voice message bhej de. SMS permission lagegi; carrier charges lag sakte hain.",
                { p.missedCallSms }, { v -> p.missedCallSms = v; if (v) smsLauncher.launch(Manifest.permission.SEND_SMS) })
            TextPref("Missed call SMS text", { p.missedCallSmsText }, { p.missedCallSmsText = it })
            Text(
                "Note: Android koi bhi app ko bina call uthaye caller ki awaaz record karne nahi deta, isliye Badshah call uthata hi nahi. " +
                    "Voice message ke do sahi tareeke: upar wala SMS (caller WhatsApp voice note bhejega) ya apne SIM ka voicemail (niche button).",
                fontSize = 12.sp, color = BColors.Soft
            )
            ActionButton("Voicemail / call forwarding settings") { Actions.settings(ctx, "android.telecom.action.SHOW_CALL_SETTINGS") }
        }

        Section("Busy mode") {
            Text(
                "Busy mode: call silent hoti hai, caller log hota hai, aapko notification milti hai, aur chaho to caller ko SMS jata hai.",
                fontSize = 12.sp, color = BColors.Soft
            )
            BoolPref("Busy mode", null, { p.busyMode }, { p.busyMode = it })
            BoolPref("Caller ko auto SMS bhejo", "SMS permission lagegi; carrier charges lag sakte hain",
                { p.busySms }, { v -> p.busySms = v; if (v) smsLauncher.launch(Manifest.permission.SEND_SMS) })
            TextPref("SMS text", { p.busySmsText }, { p.busySmsText = it })
            ActionButton("Call screening role allow karo") {
                if (Build.VERSION.SDK_INT >= 29) roleLauncher.launch(ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
            }
        }

        Section("Phone lock") {
            ActionButton(if (Actions.adminActive(ctx)) "Device admin: ON (band karne ke liye dabaiye)" else "Device admin activate karo") {
                if (Actions.adminActive(ctx)) {
                    ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java).removeActiveAdmin(Actions.adminComponent(ctx))
                    Assistant.tick++
                } else Actions.requestAdmin(ctx)
            }
            ActionButton("Accessibility settings (WhatsApp send + lock)") { Actions.settings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }

        Section("Account (AI provider)") {
            val currentProvider = com.badshah.ai.core.AiProvider.provider(p.aiProvider)
            Text("Login: ${p.owner}   •   Provider: ${currentProvider.label}   •   Model: ${p.aiModel.ifBlank { p.keyModel.ifBlank { currentProvider.defaultModel } }}", fontSize = 13.sp)
            Text(
                "API key Android Keystore se encrypt hokar phone par save hoti hai. AI sawal selected provider ko bheje jaate hain; WhatsApp messages nahi.",
                fontSize = 12.sp, color = BColors.Soft, modifier = Modifier.padding(top = 4.dp)
            )
            var newKey by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            ActionButton("Provider badlein: ${currentProvider.label}") {
                val idx = com.badshah.ai.core.AiProvider.providers.indexOfFirst { it.id == p.aiProvider }
                p.aiProvider = com.badshah.ai.core.AiProvider.providers[(idx + 1) % com.badshah.ai.core.AiProvider.providers.size].id
                newKey = ""; status = "Selected provider: ${com.badshah.ai.core.AiProvider.provider(p.aiProvider).label}. Is provider ki apni key daalein."
                Assistant.tick++
            }
            key(currentProvider.id) { TextPref("${currentProvider.label} API key", { "" }, { newKey = it }, secret = true) }
            key(currentProvider.id) { TextPref("Model ID (blank = provider default)", { p.aiModel }, { p.aiModel = it.trim() }) }
            if (status.isNotBlank()) Text(status, fontSize = 12.sp, color = BColors.Saffron, modifier = Modifier.padding(bottom = 4.dp))
            ActionButton(if (busy) "Verify ho rahi hai…" else "Key verify karke save karein") {
                if (busy) return@ActionButton
                val providerId = p.aiProvider
                val problem = com.badshah.ai.core.AiProvider.keyProblem(providerId, newKey)
                if (problem != null) { status = "❌ $problem"; return@ActionButton }
                busy = true; status = "${com.badshah.ai.core.AiProvider.provider(providerId).label} se verify ho rahi hai…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        try { com.badshah.ai.core.AiProvider.validate(providerId, newKey, p.aiModel) }
                        catch (e: Exception) { com.badshah.ai.core.AiProvider.Check.Retry("Kuch gadbad hui (${e.javaClass.simpleName}).") }
                    }
                    when (r) {
                        is com.badshah.ai.core.AiProvider.Check.Ok -> {
                            p.saveKeyFor(providerId, com.badshah.ai.core.AiProvider.cleanKey(newKey))
                            p.aiModel = r.model; p.keyModel = r.model; p.loggedIn = true
                            status = "✅ Key save ho gayi (model: ${r.model}). ${r.note}"
                        }
                        is com.badshah.ai.core.AiProvider.Check.Bad -> status = "❌ ${r.reason}"
                        is com.badshah.ai.core.AiProvider.Check.Retry -> status = "⚠️ ${r.reason}"
                    }
                    busy = false; Assistant.tick++
                }
            }
            ActionButton("Logout") { Assistant.logout() }
        }

        Section("Music") {
            Text(
                "\"Gaana bajao\" par pehle phone ka default music app (${Actions.defaultMusicLabel(ctx)}) use hota hai. " +
                    "\"YouTube pe ... bajao\" ya \"Spotify pe ... bajao\" bolne par seedha wahi app khulta hai.",
                fontSize = 12.sp, color = BColors.Soft
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Phone mein gaana na mile to: ", fontSize = 14.sp)
                var fb by remember { mutableStateOf(p.musicFallback) }
                TextButton(onClick = { fb = "youtube"; p.musicFallback = "youtube" }) { Text(if (fb == "youtube") "● YouTube" else "YouTube") }
                TextButton(onClick = { fb = "spotify"; p.musicFallback = "spotify" }) { Text(if (fb == "spotify") "● Spotify" else "Spotify") }
            }
        }

        Section("OPPO / ColorOS background fix") {
            ActionButton("Battery optimisation settings") { Actions.settings(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
            ActionButton("App info (Auto-start, background pop-up allow karo)") {
                Actions.start(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
        }
    }
}
