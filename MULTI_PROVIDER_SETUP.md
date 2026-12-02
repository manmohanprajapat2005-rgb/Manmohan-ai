# Badshah AI v1.4 — Multi-provider setup

## Supported providers

1. Google Gemini (native Gemini API)
2. OpenAI
3. OpenRouter
4. Groq
5. Mistral
6. DeepSeek
7. Cerebras
8. Together AI
9. NVIDIA NIM

## First login

1. Open Badshah AI and enter your display name.
2. On the `AI Provider` line, tap to cycle through the supported providers.
3. Enter that provider's API key.
4. Optionally enter a model ID. Leave it blank to use the app's configured default model.
5. Tap Login. The app sends a small verification request to the selected provider. The app opens only after successful verification.

## Change provider or key later

Open Settings → Account (AI provider). Use `Provider badlein` to select a provider, enter that provider's own key, and verify/save it. You can also edit the model ID there. If the model ID is blank, the adapter's default is used.

## Important compatibility notes

- API keys are provider-specific. An OpenAI key will not authenticate with Groq, Gemini, or another provider.
- Gemini uses Google's native `generateContent` API. The other listed providers use an OpenAI-compatible `/chat/completions` endpoint.
- Some providers may require a different model ID, account activation, billing setup, or region availability. If a provider changes its API contract, its adapter may need an update.
- Provider pricing and free quotas are outside Badshah's control. A free tier is not guaranteed.
- Credentials are encrypted at rest using Android Keystore and sent over HTTPS in request headers. Client-side apps cannot make an API key absolutely secret from a device owner with advanced access.
- Existing Gemini credentials from v1.3 remain usable; `gemini` is the default provider during migration.

## Build

Open this folder in Android Studio and let Gradle sync. Build with **Build → Make Project** or run the app on a device. This source bundle does not include a prebuilt APK.
