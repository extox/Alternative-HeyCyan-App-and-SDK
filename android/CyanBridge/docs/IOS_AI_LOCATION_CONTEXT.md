# iOS location context for glasses AI questions

HeyCyan glasses have no GPS. On iOS, CyanBridge already used CoreLocation for weather and for Wi-Fi checks. Glasses voice and photo questions now receive the iPhone's current location as optional context, so "what's nearby", "where am I" and place questions can use a real position.

## Architecture

```
IosLocation (one CLLocationManager, When-In-Use)
        │  weather locate()
        │  AI snapshotForAi() / cachedFix()
        ▼
IosLocationContext  →  AiLocationContext (common)
        │                    │
        │                    ├─ LocationContextResolver (fresh, else cache ≤ 30 min, else omit)
        │                    └─ LocationContextFormatter
        ▼
AiQuestionContext  →  voice / photo / Live / remote payloads
```

- **Shared provider** (`shared/location/`): `LocationFix`, cache fallback, formatting, and `AiQuestionContext`. JVM/`portabilityTest` covers this without CoreLocation.
- **iOS source** (`IosLocation` in `IosLocalAnswers.kt`): the same manager weather already uses. AI snapshots never wait on the permission sheet and never fail the question. Reverse geocoding (`CLGeocoder`) runs in the background; a cached locality/city/country is attached when it is already known.
- **Install**: `IosAppController` calls `IosLocationContext.install()` so `AiLocationContext.source` is the CoreLocation adapter.

## Privacy toggle

Settings ▸ **Attach location to AI questions** (`AssistantPrefs.AiLocation.attachToQuestions`, default on). Accessible Settings shows the same switch. Off: every engine omits location. On: location is still omitted when permission is denied/restricted, a fresh fix times out, and no recent cache exists.

`NSLocationWhenInUseUsageDescription` now states that location is also used as AI question context.

## Payload format

The block is labelled so models use it for place questions and ignore it otherwise:

```
User location context (use only when the question depends on place; ignore otherwise):
- latitude: 37.56650
- longitude: 126.97800
- accuracy_m: 42
- age_s: 12
- freshness: recent
- locality: Jung-gu
- city: Seoul
- country: KR
```

Unknown accuracy or place fields are left out. The block stays within 480 characters; spoken `turn_note` stays within the relay's 600-character cap.

Injection points:

| Path | Where location is attached |
|---|---|
| Transcript voice / photo | User question text (`IosAssistantBrain`) |
| On-device spoken (LiteRT-LM / llama.cpp) | User turn next to the clock (`IosSpokenPrompts.clock`) |
| Pro / free-cloud spoken | Decision `turn_note`; answer system clock line |
| Self-hosted OpenAI-compatible | Same user message as transcript questions (`IosRemoteOpenAiClient`) |
| Gemini Live | Session `systemPrompt` / token `system_prompt` |

Location is kept out of the on-device system prompt so the prompt cache key stays stable.

## Future providers (Gemini Pro, Grok API)

Call the shared builder; do not add a second CoreLocation stack:

```kotlin
val asked = AiLocationContext.attachToUserText(question)
val messages = AiLocationContext.attachToMessages(chatMessages)
val system = AiLocationContext.attachToSystemInstruction(systemPrompt)
```

`AiLocationContext.blockForQuestion()` returns null when the toggle is off or no usable fix exists. Hosts without a `LocationContextSource` send questions unchanged.

## Tests

- `shared/src/commonTest/.../location/LocationContextTest.kt`: formatting, cache fallback, omission when disabled/unavailable, OpenAI payload injection, Gemini Live setup injection, spoken turn-note length.
- Linux CI can run `:shared:portabilityTest` and `:shared:iosCompileCheck`. Simulator/`CLLocationManager` behaviour and the Xcode host still need macOS.
