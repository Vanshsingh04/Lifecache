# LifeCache: submission write-up (SNH-AD-05)

## One-line pitch
LifeCache rebuilds a past event from scattered phone data, fully on-device, and shows exactly which parts are
direct evidence and which are AI inference.

## Problem
Photos, screenshots, voice notes, locations, calendar events, messages, documents and app activity sit in separate
apps. Nothing connects them into "what actually happened", and nothing says how much to trust each piece.

## Solution
A native Android app (Kotlin, Jetpack Compose) with a deterministic on-device engine:
1. Ingest 8 signal types (MediaStore, Calendar, SMS, chat notifications, UsageStats, location, documents, dictated notes).
2. Align time: EXIF vs file time, timezone-error detection, duplicate merging, impossible-travel rejection.
3. Cluster signals into episodes (45 min silence or 0.6 km move; calendar plans anchor and name episodes).
4. Reconstruct a timeline of DIRECT, INFERRED and PLANNED entries, each with a confidence score, a named rule and its evidence.
5. Handle contradictions (venue mismatch, cancelled plan, late start, impossible travel, timestamp skew, duplicates) and state how each was resolved.

## Requirement coverage
| Required | Delivered |
| --- | --- |
| Multimodal data ingestion | DeviceIngestor, MessageListener, VoiceCapture |
| Temporal event alignment | Aligner |
| Event clustering | Clusterer |
| Evidence confidence | Source reliability + noisy-OR corroboration |
| Missing-event inference | Arrival, departure, moves, gaps, payments, presentation, plan outcome |
| Contradiction handling | 6 kinds, shown as resolved or unresolved cards |
| Timeline reconstruction | Timeline screen, lane graph, text export |

## Privacy
No INTERNET permission. Data lives in app storage and can be deleted in one tap. Dictation uses Android's speech
recognizer with the offline preference; true offline operation depends on the phone's installed speech pack.

## Honest limits
Rule-based inference, not a learned model. Existing audio files are placed in time but not transcribed.
SMS and usage-access permissions are restricted by Play Store policy (fine for a sideloaded prototype).
Place names for real data come from known places, calendar locations, or are auto-learned.

## Demo flow (about 2 minutes)
1. Home: signals, episodes, conflicts, "no internet permission" badge.
2. Ask: "What happened during my college presentation last Thursday?"
3. Filter Direct vs Inferred; tap "Arrived" to show reasoning and evidence.
4. Contradiction cards: venue change, forwarded Goa photo, timestamp skew, duplicate photo.
5. Graph screen: tap a node to see its links.
6. Ask about the DBMS lab: "likely cancelled" instead of a false event.
7. Dictate a moment note live and ask about it.
