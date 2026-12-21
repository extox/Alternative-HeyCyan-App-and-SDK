# Direct Gemini API on iPhone (HeyCyan W610)

This fork answers glasses questions with **your own Google AI Studio Gemini API key**. You do not need a CyanBridge account, CyanBridge Pro, or the heavy on-device `llama.xcframework` / `CLiteRTLM.xcframework` builds.

It builds on [PR #1](https://github.com/extox/Alternative-HeyCyan-App-and-SDK/pull/1), which already attaches iPhone CoreLocation context to glasses AI questions.

## 1. Get a free Gemini API key

1. Open [Google AI Studio](https://aistudio.google.com/apikey).
2. Sign in with a Google account.
3. Create an API key and copy it.

Keep the key private. The iPhone stores it in the Keychain.

## 2. Build the iOS host

1. Install Xcode and JDK 17. Homebrew is enough:

```bash
brew install openjdk@17
```

The Xcode **Build CyanBridgeShared** script uses `/usr/libexec/java_home -v 17` when that works, otherwise Homebrew’s `/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`.

2. Open `ios/QCSDKDemo.xcodeproj` and select the **CyanBridgeKMPHost** scheme.
3. Build and run on an iPhone 16 Pro (or the simulator). Swift Package Manager resolves `ios/LocalModels` without Bazel, cmake, or a 10 GB native LLM build.

## 3. Enter the key in Settings

1. Open **Settings ▸ AI provider**.
2. Turn on **Use Direct Gemini API**.
3. Paste the Gemini API key.
4. Leave the default models unless you want others:
   - Text and photo: `gemini-2.5-flash`
   - Gemini Live: `gemini-2.5-flash-native-audio-preview`
5. Leave **Google Search grounding** on (default) so news, weather, prices, and nearby places can use live web search.
6. Tap **Save Gemini settings**.

A remote OpenAI-compatible server (Grok, OpenAI, or a self-hosted server) is still available under **Configure remote server**. Direct Gemini takes priority when it is enabled and a key is saved.

## 4. Ask the glasses

- Voice questions, W610 AI photo questions, and in-app chat go to  
  `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`.
- Photo questions send the JPEG as `inline_data`.
- With Search grounding on, the request includes `tools: [{ "google_search": {} }]`.
- If **Attach location to AI questions** is on, CoreLocation coordinates from PR #1 are added so “near me” questions can use your position.

## 5. Gemini Live

Say the Live start phrase, or use **Start Gemini Live**. With a Direct Gemini key saved, Live opens Google’s WebSocket:

`wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=…`

No CyanBridge relay login or relay token is required. Search grounding is declared in the Live setup when the toggle is on, and the same CoreLocation block is attached to the Live system instruction.

## 6. What this build does not include

On-device GGUF / LiteRT-LM models are stubbed out so the app builds without native LLM toolchains. Settings no longer asks you to download a local model when Direct Gemini is configured.
