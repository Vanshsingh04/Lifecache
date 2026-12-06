# LifeCache

**Personal experience reconstruction engine for Android.** Ask "What happened during my college presentation last Thursday?" and LifeCache rebuilds the event from your scattered phone data, entirely on-device, and shows which parts are **direct evidence** and which are **AI inference**.

Built for the Spectov App Development hackathon, problem statement **SNH-AD-05**.

---

## The problem

Photos, screenshots, voice notes, locations, calendar events, messages, documents and app activity live in separate apps. Nothing joins them into "what actually happened", and nothing tells you how much to trust each piece.

## What LifeCache does

It turns fragmented signals into a **temporally reconstructed experience graph** and a timeline you can question.

| Requirement | How LifeCache delivers it |
| --- | --- |
| Multimodal ingestion | Photos and screenshots (EXIF time and GPS), voice notes, calendar, SMS, chat notifications, app usage, location, documents folder, dictated notes |
| Temporal event alignment | Fixes camera vs file timestamps, detects timezone errors, merges duplicates |
| Event clustering | Splits the day into episodes after 45 min of silence or a 0.6 km move; calendar plans anchor and name episodes |
| Evidence confidence | Per-source reliability plus corroboration across independent source types |
| Missing-event inference | Arrival, departure, moves, unrecorded gaps, likely payments, presentation delivered, plan confirmed or cancelled |
| Contradiction handling | Six kinds of conflict, each shown with how it was resolved |
| Timeline reconstruction | Timeline view, lane graph, and plain-text export |

### Direct evidence vs inference

Every timeline entry is one of three types, and the UI never blurs them:

- **DIRECT** (solid, green): seen in a real signal, such as a photo, GPS fix or message.
- **INFERRED** (dashed, purple): reasoned by the engine. Each one names its rule, its time window and the evidence behind it.
- **PLANNED** (grey): calendar intent with no proof it happened.

You can **confirm or reject** any inferred entry. The engine remembers and re-scores it.

### Example

Query: `What happened during my college presentation last Thursday?`

```
09:06  [INFERRED 83%]  Arrived at Campus Main Block
09:12  [DIRECT   91%]  At Campus Main Block (GPS)
09:40  [DIRECT   88%]  Opened LifeCache_Final.pptx
09:52  [DIRECT   98%]  Message: "Venue changed to Seminar Hall, Block C"
10:03  [DIRECT   94%]  Recorded audio (16 min)
10:03  [INFERRED 89%]  Delivered the presentation
10:21  [DIRECT   95%]  Captured photograph at Seminar Hall
10:45  [DIRECT   97%]  Shared LifeCache_Report.pdf with Prof. Mehta
11:03  [INFERRED 66%]  Left Seminar Hall
```

Contradictions handled on that same query:

| Conflict | Resolution |
| --- | --- |
| Calendar says Room 204, GPS and a message say Seminar Hall | Trusted observed evidence over the plan |
| A forwarded beach photo is geotagged 500 km away | Discarded its GPS tag, kept the photo |
| A group photo's file time is 10:58 but EXIF says 10:24 | Used the EXIF capture time |
| The same photo stored twice | Merged into one piece of evidence |

## How it works

```mermaid
flowchart LR
    A[Ingest<br/>8 source types] --> B[Align<br/>fix time, dedupe,<br/>reject GPS jumps]
    B --> C[Cluster<br/>episodes, calendar anchors]
    C --> D[Reconstruct<br/>direct + inferred entries,<br/>confidence]
    B --> E[Contradiction checks]
    D --> F[Timeline + graph UI]
    E --> F
```

- **Rules, not a cloud LLM.** Alignment, clustering, confidence and inference are deterministic Kotlin code. That makes the app private, explainable and testable on a plain JVM.
- **Confidence** combines source reliability with corroboration: independent source types near the same moment raise confidence. Unresolved contradictions lower it.
- **Observed beats planned.** When a calendar plan disagrees with GPS, messages or photos, the engine trusts the observed evidence and records the conflict.
- **Offline questions.** "last Thursday", "yesterday evening" and topic synonyms are parsed on the phone.

## Tech stack (App Development track)

| Field | Answer |
| --- | --- |
| Platform | Android (min SDK 26, target SDK 34) |
| Framework | Native Android: Kotlin, Jetpack Compose, Material 3 |
| Backend and APIs | None, by design. The problem asks for an on-device system, so the app has no INTERNET permission. Its internal API is the `LifeCacheEngine` Kotlin interface |
| Database | SQLite (`SQLiteOpenHelper`): `signals` and `feedback` tables; SharedPreferences for settings |
| Authentication | No accounts. Optional biometric or device-PIN app lock (BiometricPrompt) |
| Device APIs | MediaStore, ExifInterface, CalendarContract, SMS provider, NotificationListenerService, UsageStatsManager, LocationManager, WorkManager, Storage Access Framework, SpeechRecognizer, BiometricPrompt, share sheet |
| Architecture | MVVM with one-way data flow; a pure-Kotlin engine with no Android imports |
| Build and deploy | Gradle wrapper, R8 release build, environment-variable signing, GitHub Actions CI |

## Project structure

```
app/src/main/java/com/lifecache/
├── engine/    Aligner, Clusterer, Reconstructor, PlanChecker, QueryParser, DemoData (pure Kotlin)
├── ingest/    DeviceIngestor, MessageListener, LocationLogger, VoiceCapture
├── data/      SignalDb (SQLite), SignalStore, TimelineExporter
├── security/  AppLock (biometric)
└── ui/        Home, Timeline, Graph, Sources, Onboarding, Lock screens
docs/          ARCHITECTURE.md, BUILD.md, PRIVACY.md
```

## Run it

Requirements: Android Studio (Koala or newer), JDK 17, Android SDK 34.

1. Open this folder in Android Studio and let Gradle sync.
2. Run on a phone (USB debugging) or an emulator.
3. **Demo mode is on by default.** A synthetic week is generated relative to today, so the example question above works immediately with no permissions.
4. For real data, open **Sources**, grant permissions, enable usage and notification access, optionally link a documents folder, then tap **Ingest**.

Command line:

```bash
./gradlew testDebugUnitTest     # engine unit tests (run on the JVM)
./gradlew assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
```

Release signing and CI details are in [docs/BUILD.md](docs/BUILD.md).

## Demo script (2 minutes)

1. Home screen: signal count, episodes, conflicts, "no internet permission" badge.
2. Ask the example question and read the summary and confidence.
3. Filter to Direct, then Inferred. Expand "Arrived" to see its reasoning and evidence.
4. Tap **Yes, this happened** on an inferred entry and watch the confidence update.
5. Scroll to the contradiction cards.
6. Open the graph and tap a node.
7. Ask about the cancelled DBMS lab: LifeCache says "likely cancelled" instead of inventing an event.

## Privacy

- No INTERNET permission: the app cannot send data off the phone.
- Data lives in app-private SQLite with Android backup disabled, and one tap deletes it.
- Every permission is optional, and demo mode needs none.
- Optional biometric app lock.

See [docs/PRIVACY.md](docs/PRIVACY.md).

## Limitations

- Inference is rule-based, not a learned model.
- Voice recordings already on the phone are placed on the timeline by time and length but not transcribed. New notes can be dictated in the app.
- Dictation uses Android's speech recognizer. Whether it runs offline depends on the phone's installed speech pack.
- Place names for real data come from calendar locations or are auto-learned.
- Google Play restricts SMS and usage-access permissions, so a Play release would need a build variant without SMS. The hackathon build is a sideloaded APK.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build and deployment](docs/BUILD.md)
- [Privacy](docs/PRIVACY.md)
- [Submission write-up](SUBMISSION.md)
