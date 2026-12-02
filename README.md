# BADSHAH AI (Android, Kotlin + Jetpack Compose)

## APK kaise banayein
**A) Android Studio (PC):** File > Open > is folder ko kholo > sync hone do > Build > Build APK(s).
APK: app/build/outputs/apk/debug/app-debug.apk -> phone mein copy karke install karo.

**B) PC nahi hai?** Is folder ko GitHub repo mein upload karo. Actions tab > "Build APK" > Run workflow.
Khatam hone par "BadshahAI-debug-apk" artifact download karo.

## Phone par pehli baar
1. App kholo > Setup card mein sab Allow karo.
2. Settings mein apna naam daalo.
3. Assistant service ON karo (mic notification dikhegi).
4. OPPO: Battery optimisation hatao, Auto-start ON, "Display pop-ups while running in background" ON.

## Gemini
Settings > Online brain mein SIRF API key paste karo. Model ka naam kuch nahi dalna, Badshah khud chal jaane wala model chun leta hai.

## Naye features (v1.1)
- Incoming call par caller ka naam bolta hai (Call screening role zaroori).
- "Tumhara developer kaun hai?" -> "Mujhe Manmohan sir ne develop kiya hai, aur mera dimag Gemini ki API key hai."
- "X ko message bhejo ki ..." -> WhatsApp chat khulti hai aur Send khud dabta hai (Accessibility ON karo). Message sirf wahi jaata hai jo "ki" ke baad bola.
- "X ko call karo" -> default SIM 1. "SIM 2 se call karo" bolne par SIM 2.
- "<gaana> bajao" -> pehle phone ke downloaded gaane, nahi mile to YouTube par seedha play. "YouTube pe <gaana> bajao" -> seedha YouTube.
- Badshah KABHI call nahi uthata. Call miss ho to bolta hai, History mein save karta hai, aur (optional) caller ko SMS bhejta hai ki WhatsApp par voice message bhej do (Settings > Calls).
- "X ko WhatsApp call karo" / "X ko WhatsApp video call karo" -> seedha WhatsApp call. WhatsApp par incoming/missed call ka naam bhi bolta hai.
- Battery 20/10/5% aur full hone par apne aap bolta hai (Assistant service ON ho tab).
- WhatsApp message padhne ke 2 second baad mic khulta hai: reply boliye (turant bhej deta hai) ya chup rahiye.
- Male voice: Settings > "Agli male voice try karo" se voice chuniye, pitch slider se gehrai.

## Naya (v1.3)
- **Music:** "gaana bajao" / "<gaana> bajao" par pehle phone ka **default music app** (Settings > Music mein naam dikhta hai). Gaana na mile to Settings ke hisaab se YouTube ya Spotify.
  - "YouTube pe <gaana> bajao" -> seedha YouTube video play.
  - "Spotify pe <gaana> bajao" -> seedha Spotify (Spotify installed hona chahiye; free account par kabhi-kabhi sirf search khulti hai).
- **WhatsApp padhna:** ek saath aaye kai messages ek hi baar mein padhe jaate hain, purane messages dobara nahi; aap bol rahe ho to naya message queue mein rukta hai aur baad mein padha jata hai.
- **WhatsApp bhejna:** Accessibility service har 350 ms Send button dhundti hai (chat dheere khule tab bhi chalta hai), mic/voice-note button kabhi nahi dabati, aur number WhatsApp par na ho to bata deti hai. Reply notification hat jaye to contact ek hi mile tab chat kholkar khud bhej deti hai.
- Login screen mein animations: ghoomti border wali card, taaj ke ripple rings, taare, shake-on-error, shine wala button, success tick.

## Multi-provider AI (v1.4)

Badshah can use one selected provider at a time. Supported adapters:

- Google Gemini (native Gemini API)
- OpenAI
- OpenRouter
- Groq
- Mistral
- DeepSeek
- Cerebras
- Together AI
- NVIDIA NIM

The non-Gemini adapters use the OpenAI-compatible Chat Completions API. Each provider requires its **own** API key and a model ID that is available to that key. The model field can be left blank to use the app's default model for that provider. A key from one provider cannot be substituted for another provider's key. Provider pricing/free quotas are controlled by the provider and may change; Badshah does not make those APIs free.

Keys are encrypted with Android Keystore through `SecureBox` and sent only in HTTPS authorization headers. This protects stored credentials at rest, but no API key embedded in a client app can be guaranteed secret from a device owner with sufficient access. Never commit keys to source control.

Gemini remains supported and existing v1.3 Gemini credentials are migrated automatically. Voice, local commands, WhatsApp, call and notification features remain in their existing modules.
