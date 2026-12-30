# Forma

An Android app that works as a nutrition coach and a home personal trainer. The AI behind it is your choice: Claude, Google's Gemini (which has a free tier), or Gemini Nano running on the phone itself.

- **Meals from a photo.** Photograph a plate, add a sentence if it helps ("cooked in butter, ate half"), and get calories, macros and 14 vitamins and minerals per item. You can correct the portion or remove items before saving.
- **A trainer that plans around your home.** Tell it what equipment you own. It writes a session on the spot (strength, HIIT, cardio, yoga or mobility) for the time and energy you have, walks you through it with timers, and uses what you actually did and how hard it felt to progress the next one.
- **Weights that go up.** List the weights you have (each dumbbell, kettlebell, bar load). During a session you confirm the weight on every set, and the trainer plans the next step from what you logged: up to your next weight when you hit every rep, more reps or a slower tempo when the jump is too big. Each lift shows where it started and where it is now.
- **Samsung Health.** Through Health Connect, Forma reads steps, sleep, weight, resting heart rate and workouts recorded elsewhere, and writes your meals (with nutrients) and finished sessions back.
- **A coach to talk to.** Chat that knows your meals, training history, targets and health data, plus a short daily insight.
- **Food ideas that fit how you eat.** Say once whether you eat everything or are pescatarian, vegetarian, vegan, halal or kosher, tick any allergies or foods you leave out, and add anything else in your own words. The coach treats all of it as a firm rule in chat, in the daily insight and in meal notes, and reads an ambiguous photo (a burger, the milk in a coffee) as the version you would eat.

## Install

Requires Android 9 or later.

**From a release.** On the phone, download the APK from the [latest release](https://github.com/TioGlo/forma/releases/latest) and open it. Android asks once to let your browser or file manager install apps, and Play Protect may offer to scan it, because it does not come from the Play Store. Then follow Set up below: the app needs an AI provider, and Gemini's free tier is enough to try it. To update later, download the newer APK and open it the same way: Android installs it over the old one and keeps your data.

**From source.**

```bash
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release APK is about 8 MB. `./gradlew :app:assembleDebug` also works but produces a much larger, unoptimized APK.

The APKs under Releases are signed with the author's development key, and a build you make yourself is signed with your own machine's debug key. Android only installs an update over a copy signed with the same key, so uninstall one before installing the other (that removes the app's data).

**Publishing an update.** A new release installs over the last one only if it is signed with that same key and has a higher `versionCode`. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, build on the machine that holds the key (`~/.android/debug.keystore`; keep a copy of that file, because a release signed with any other key cannot update an installed copy), and check the certificate before uploading:

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
# certificate SHA-256 digest: 9ecd3bbb32e0aaabe28272d45ab13a895382c7df77e570c36809a05e177f4f71
```

Building needs the Android SDK (platform 37) and a JDK 17 or newer for Gradle. Open the folder in Android Studio, or set `sdk.dir` in `local.properties`.

## Set up

1. **Choose an AI provider** during onboarding, or later in Settings under "Your AI coach". Forma calls the provider directly from the phone, so there is no server to run. You can switch at any time; meals, sessions and the chat stay as they are.

   | Provider | What you need | Cost | Notes |
   | --- | --- | --- | --- |
   | **Claude** (Anthropic) | An API key from [platform.claude.com](https://platform.claude.com/), under API keys | Paid by use, billed to your Anthropic account. Roughly $10 to $20 a month on Opus for daily use, and well under $1 a month on Haiku (estimates, not measured). | The best meal estimates and plans. Claude Max, Ultra and Team plans include monthly API credit: claim it at claude.ai under Settings, then Billing, and create the key in the Console organization you link there. Free, Pro and Enterprise plans include none. |
   | **Gemini** (Google) | An API key from [aistudio.google.com](https://aistudio.google.com/) | Free tier, with per-minute and per-day request limits that Google sets per account | On the free tier Google may use what you send, including meal photos and the coaching summary, to improve its products. |
   | **On this phone** (Gemini Nano) | A phone that ships Gemini Nano: Pixel 9 or newer, Galaxy S25 or newer, and some other recent flagships | Free | Nothing leaves the phone. Experimental: a much smaller model, so estimates are rougher and plans simpler. Settings shows "Not available on this phone" elsewhere (a Pixel 6, for example). |

   Keys are encrypted with the Android Keystore and only ever sent to the provider they belong to.
2. **Model.** For Claude: Opus 5.6 by default, with Sonnet 5.6 and Haiku 5.5 selectable if you want faster or cheaper replies. Opus 5.6 requires your Anthropic organization to allow 30-day data retention. For Gemini: 3.8 Flash by default, with 3.5 Flash-Lite, Helium, or any model ID you type.
3. **Samsung Health (optional).** In Forma: Settings, then Connect, and allow the data types. In Samsung Health: Settings, then Health Connect, and allow it to share data. Samsung Health's steps, sleep and workouts then show up in Forma, and what you log in Forma shows up in Samsung Health. Forma reads Health Connect each time the Today screen comes to the front and once a minute while it stays there, and shows when it last checked. A figure that is behind Samsung Health has not reached Health Connect yet; Samsung Health decides when it passes data on. On Android 13 and older, install the Health Connect app from Google Play first.

## How it is built

Kotlin and Jetpack Compose, single module, no backend.

| Area | Where |
| --- | --- |
| What the app asks an AI to do, whichever provider answers | `app/src/main/java/app/forma/coach/ai/CoachAi.kt` |
| Claude (official Anthropic Java SDK) | `ai/ClaudeBackend.kt` |
| Gemini API (REST, `generateContent`) | `ai/GeminiBackend.kt` |
| Gemini Nano on the phone (ML Kit GenAI Prompt API) | `ai/OnDeviceAi.kt` |
| Prompts and JSON schemas for structured output | `ai/Prompts.kt`, `ai/Schemas.kt` |
| What the AI is told about the user on each call | `ai/CoachContext.kt`, `ai/DietText.kt` |
| Health Connect | `health/HealthConnectManager.kt` |
| Storage (Room, DataStore, Keystore-encrypted key) | `data/` |
| Colours, type and weight-plate colours | `ui/theme/Theme.kt` |
| Plates and the loaded bar | `ui/components/Plates.kt` |
| Screens | `ui/` |

Meal analysis, workout plans, exercise swaps and post-session debriefs use structured outputs on Claude and Gemini, so replies match the schema the app decodes. Chat streams. Every call carries a compact summary of the profile, equipment, today's food, the last week of nutrition, recent sessions with the reps and weights actually logged, and Health Connect data. That summary is how the trainer builds up over time.

### Weights and progression

- Weights are stored in kilograms and shown in the unit chosen in the profile (`data/Weights.kt`). Each piece of equipment that comes in weights holds the list of weights owned.
- A plan gives every weighted exercise a number (`weight`, `weight_unit`) as well as the load in words. When the user owns weights but has not said which, the trainer is told not to guess: it describes the effort instead and the app asks what was used.
- The player logs the weight with each set. It starts at the prescribed weight, or at the last weight lifted on that exercise, carries from set to set, and steps along the owned weights. The finish screen lists every weighted exercise once more so a weight can be filled in or corrected before saving.
- What the trainer reads (`ai/TrainingText.kt`): the owned weights, each recent session with the weight per set, and `lift_progress`, the last four sessions of every lift by name. The debrief is also told how each lift compares with the time before.
- An exercise is matched across sessions by its name, ignoring case, punctuation and a plural s. The trainer is asked to keep the names of the main lifts stable for that reason.

### How the user eats

- The profile holds a way of eating, a set of foods left out and free notes (`data/Diet.kt`). The way of eating is empty until the user answers, which is not the same as eating everything: until then the home screen asks, and the coach is told not to assume meat, fish, dairy or eggs.
- `ai/DietText.kt` writes this into the `how_they_eat` block of every request, with a one-line form for the on-device model. A food the way of eating already rules out is not listed twice.
- The prompts that can name a food (meal analysis, daily insight, chat) carry the rules for using it: every suggestion fits, foods outside the limits are not mentioned, and a logged meal is still recorded as what it is.
- Changing how you eat clears today's insight, since it may name a food that no longer fits.

Claude requests opt in to Anthropic's server-side fallback, so if a safety classifier declines a request on the chosen model the API retries it on another model instead of returning a refusal.

The Gemini backend sends the response schema in the form Google's REST guide documents now (`generationConfig.responseFormat`). If the API answers that it doesn't know that field, the app steps down to the earlier form (`responseMimeType` with `responseJsonSchema`), and after that to describing the JSON shape in the prompt. It does the same with thinking levels a model turns down.

Gemini Nano has room for about 4,000 tokens of prompt and reply together and is not held to a schema. For it the app uses shorter prompts, a cut-down summary of the user, a JSON outline in the prompt, and lenient decoding with one retry. The on-device path follows ML Kit's published API but has not been run on a phone that has the model.

## Testing

```bash
./gradlew :app:testDebugUnitTest
```

Unit tests cover target calculations, workout step sequencing, streak logic, the rules that protect logged sessions (an in-progress session is never deleted or rewritten, and a session's end time is when training stopped), sleep from overlapping sources, the day that step totals are read for, agreement between the schemas sent to the AI and the classes that decode its replies, the Gemini request and response format (including errors and blocked replies), and the clean-up applied to plans from a model that isn't held to the schema.

To run the whole app without an API key or spending credits, `tools/mock_ai_api.py` stands in for the Claude API and the Gemini API with canned replies and logs every request it receives:

```bash
python3 tools/mock_ai_api.py 8787
./gradlew :app:installDebug -Pforma.apiBaseUrl=http://10.0.2.2:8787   # 10.0.2.2 is the host, seen from the emulator
```

Enter any text as the API key, for either provider. A few phrases make the server misbehave on purpose: a message containing `simulate overload` gets an overload error, `not food` gets a meal reply saying nothing edible was found, a Claude key starting `sk-ant-bad` or a Gemini key starting `bad` is rejected, and in chat `think slowly` or `write slowly` stretches the reply so stopping it can be tried. For Gemini, `simulate quota` returns a rate-limit error and `simulate blocked` a blocked prompt, and a key containing `noformat`, `noschema` or `nothink` makes the server refuse the newest schema field, every schema field, or thinking levels, to exercise the fallbacks. `assembleReleaseTest` with the same property builds the optimized release code against the test server. The plain `release` build ignores the property and always talks to the real API.

## Notes

Forma gives general fitness and nutrition guidance, not medical advice. Nutrient values estimated from a photo are approximate. Meals, sessions and health data stay on the phone and are excluded from device backup; a meal photo or the coaching summary is sent to the provider you chose (Anthropic or Google) only when you ask the AI for something, and with the on-device model it is not sent at all.

## Licence

Forma's code is under the MIT licence: see [LICENSE](LICENSE).

The typefaces are Anybody and Golos Text, both under the SIL Open Font License, not MIT. Their licences ship in `app/src/main/assets/licenses/`.
