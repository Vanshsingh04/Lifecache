# LifeCache architecture

## Layers
```
UI (Jetpack Compose)        ui/        Home, Timeline, Graph, Sources, Onboarding, Lock
  |  state + events
ViewModel                   ui/LifeCacheViewModel   single source of UI state (mutableStateOf)
  |
  +-- Engine (pure Kotlin)  engine/    Aligner -> Clusterer -> Reconstructor, PlanChecker, QueryParser
  +-- Ingestion             ingest/    DeviceIngestor, MessageListener, LocationLogger, VoiceCapture
  +-- Data                  data/      SignalDb (SQLite), SignalStore (settings), TimelineExporter
  +-- Security              security/  AppLock (BiometricPrompt)
```
Pattern: MVVM with one-way data flow. The UI reads state from the ViewModel and sends events back.
The engine has no Android imports, so it compiles and is tested on a plain JVM.

## Data flow for one question
1. Raw signals load from SQLite (plus the demo generator when demo mode is on).
2. `LifeCacheEngine.build` aligns time, resolves places, drops impossible locations, clusters episodes, runs plan checks.
3. `reconstruct(query)` parses the question offline, ranks episodes, and builds a timeline.
4. Each entry is DIRECT, INFERRED or PLANNED, with confidence, a rule name and evidence ids.
5. The UI renders the timeline, contradiction cards and the lane graph.

## Backend and APIs
There is no network backend, by design: the problem statement asks for an on-device system and the app declares no
INTERNET permission. The only API boundary is the engine's Kotlin interface (`build`, `parse`, `reconstruct`,
`reconstructEpisode`). A sync server (for example Ktor) is a possible future extension and is not built.

## Database
SQLite through `SQLiteOpenHelper` (framework, no extra library). Table `signals`
(id, origin, type, ts, end_ts, title, detail, lat, lon, source, meta JSON) with indexes on `ts` and `origin`.
`origin` separates bulk-ingested rows (replaced on each ingest) from live rows (notifications, location trail,
dictation). A second table, `feedback` (entry_id, verdict), stores the user's confirm / reject answers on inferred
timeline entries; schema version 2. Settings live in SharedPreferences. The database is in app-private storage and Android backup is off.

## Authentication
No accounts or passwords. Optional app lock using `BiometricPrompt` (fingerprint, face, or phone PIN from
Android 11). The app re-locks after 30 seconds in the background.

## Device capabilities and APIs
| Capability | Android API |
| --- | --- |
| Photos, screenshots, audio files | MediaStore, ExifInterface (capture time, GPS) |
| Calendar | CalendarContract.Instances |
| SMS | Telephony content provider (READ_SMS) |
| Chat notifications | NotificationListenerService |
| App activity | UsageStatsManager |
| Location | LocationManager last fix; WorkManager trail about every 15 minutes |
| Documents | Storage Access Framework (OpenDocumentTree, DocumentsContract) |
| Voice dictation | SpeechRecognizer with offline preference |
| App lock | BiometricPrompt |
| Share | ACTION_SEND share sheet |

## Human-in-the-loop correction
Every non-direct timeline entry can be confirmed or rejected. The verdict is saved by entry id (ids derive from signal
ids, so they are stable across rebuilds) and applied by the engine on the next reconstruction: confirmed inferences
rise to at least 97% confidence, rejected ones drop to 5% and are labelled. Direct evidence is never altered.

## Key decisions
- Rules, not a cloud LLM: private, explainable, testable. Every inference names its rule and evidence.
- Observed evidence outranks calendar plans; conflicts are recorded, not hidden.
- Calendar entries have low base reliability (0.55) because a plan is not proof.
