# LifeCache — Personal Experience Reconstruction Engine (Android, Kotlin)

On-device app that turns fragmented signals (photos, screenshots, voice notes, location, calendar,
SMS/chat notifications, documents, app usage) into a temporal experience graph and timeline.
No INTERNET permission: nothing leaves the phone.

## Run it
1. Install Android Studio (Koala or newer), open this folder, let Gradle sync (needs internet once).
2. Plug in an Android phone (USB debugging on) or use an emulator, press Run.
3. Demo mode is ON by default: a synthetic week is generated relative to today, so
   "What happened during my college presentation last Thursday?" works immediately.
4. For real data: Sources (slider icon) -> grant permissions -> enable usage access and
   notification access -> link a documents folder -> "Ingest last 30 days".

## Architecture
- engine/ (pure Kotlin, JVM-testable): Aligner (reliability, timestamp fixes, dedupe, impossible-travel),
  Clusterer (spatio-temporal episodes, calendar anchors), Reconstructor (direct + inferred entries,
  confidence), PlanChecker (venue mismatch, cancellations, schedule shift), QueryParser (offline NL dates).
- ingest/: DeviceIngestor (MediaStore, Calendar, SMS, UsageStats, Location, SAF documents), MessageListener.
- data/SignalStore: private local JSON storage.
- ui/: Compose screens: Home, Timeline (direct vs AI inference, tap for reasoning), Graph, Sources.

## Hackathon requirement map
Multimodal ingestion -> ingest/ | Temporal alignment -> Aligner | Clustering -> Clusterer
Evidence confidence -> noisy-OR in Reconstructor | Missing-event inference -> arrival/departure/moves/gaps/payments/presentation
Contradiction handling -> 6 kinds, shown as cards | Timeline -> TimelineScreen + GraphScreen

## Status / not yet done
- Not compiled as an APK in my workspace (no Android SDK). The engine was compiled and run with kotlinc
  against the demo data; the Android/Compose code is untested - expect small fixes on first sync.
- Phase 2 added: OnboardingScreen, LocationLogger (WorkManager, ~15 min), TimelineExporter (share as text).
  Exporter was compiled and run on the JVM; the Android wiring is untested.
- Phase 3 added: VoiceCapture (dictate a moment note via Android speech recognizer, offline preferred; the app itself
  has no internet permission). Existing audio files are placed in time but not transcribed.
- UI restyled to a minimal zinc/white theme (hairline borders, flat cards, restrained status colours) inspired by 21st.dev / shadcn. This is a Compose approximation, not their React components. Untested on device.
- SUBMISSION.md holds the write-up for the submission form.
- To do: build and device test, record demo video.
