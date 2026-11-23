# Offline Android Meeting Note-Taker — Build Plan

> **Superseded (2026-11-10):** the English-only Whisper plan below was replaced by build 1.1-odia,
> which uses the Shruti Odia pack (Odia + English code-mixing, 51.4 MB) so the APK fits the 120 MB
> limit. Current state and sizes: `README.md` and `docs/VERIFICATION.md`. The rest of this file is
> kept as the original plan record.

**Goal:** one sideloadable APK, fully offline: mic → on-device speech-to-text → speaker labels → local DB → export.

### Locked decisions (confirmed)

| Decision | Choice |
|---|---|
| Speech engine | **sherpa-onnx AAR** (prebuilt native libs, Kotlin APIs) — no NDK, no JNI code |
| Language | **English-only** meetings → `whisper-tiny.en` int8, `task = "transcribe"`, `language = "en"`, no translate model |
| Delivery | **Full pipeline in one pass**; stage gates in §5 are internal checkpoints, one APK at the end |
| Build & verify | Gradle wrapper + **CLI build here**, verified on the `android-37.0` emulator; final timing on user hardware |
| Speakers | **Auto-detect**, "Person N" labels, **rename** to real names, persisted per session |
| Platform | `minSdk 26`, `targetSdk 36`, **arm64-v8a only**, Android 12+ phone |

---

## 0. Environment findings (this machine)

| Item | Status | Consequence |
|---|---|---|
| Workspace `C:\Users\user\Desktop\talk` | empty | greenfield scaffold |
| JDK | 17.0.3 | OK for AGP 8.x |
| Android SDK | platforms 34 / 36 / 37.0, build-tools 34.0.0–36.0.0, platform-tools | compile with `compileSdk 36` |
| NDK / CMake / cmdline-tools | **absent** | no `sdkmanager` → do **not** plan a hand-rolled JNI build; see §1 |
| Android Studio | installed (`C:\Program Files\Android\Android Studio`) | project must open cleanly in Studio |
| Gradle on PATH | no | generate a wrapper (distributions reachable, HTTP 200) |
| Emulator | `android-37.0 google_apis_playstore` image | verification target (virtual mic = host mic) |
| Physical device | none attached | performance numbers must be confirmed later on real hardware |
| Network to dl.google.com / Maven Central / GitHub / services.gradle.org | 200 | native libs + models downloadable at build time |

---

## 1. Three corrections to the proposed design (do these before coding)

### 1.1 Don't hand-write whisper.cpp JNI — use `sherpa-onnx`

The plan's Phase 1 (clone whisper.cpp, write CMakeLists, write JNI wrapper) is the highest-risk part of the project *and* it needs an NDK that isn't installed. `sherpa-onnx` (k2-fsa) already ships:

- a ready **Android AAR / prebuilt `libsherpa-onnx-jni.so` + `libonnxruntime.so`** (per-ABI `jniLibs`),
- a **Kotlin API** for offline ASR (including **Whisper** models, with `language` + `task = "translate"`),
- **Silero VAD** (`Vad` class, 512-sample / 32 ms frames at 16 kHz, `minSilenceDuration`, `minSpeechDuration`, returns `SpeechSegment(start, end)`),
- **speaker embedding extraction** + **offline diarization** (pyannote-segmentation-3.0 + 3D-Speaker/NeMo-TitaNet embeddings, built-in fast clustering),
- official Android demos for exactly these three (VAD, VAD+ASR, speaker diarization).

We still get "local Whisper, bundled in one APK." We just don't spend a week on NDK toolchain risk.

**Verified already (don't guess these at build time):**

- `sherpa-onnx-2.0.1.aar` is a **GitHub release asset**, not a Maven Central artifact — `repo1.maven.org/.../com/k2fsa/sherpa/onnx/` returns **404**, and the Central search API finds `g:com.k2fsa*` = 0 results.
- So: download `https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.1/sherpa-onnx-2.0.1.aar` into `app/libs/` and declare `implementation(files("libs/sherpa-onnx-2.0.1.aar"))`. Fallbacks if the AAR misbehaves: `sherpa-onnx-static-link-onnxruntime-2.0.1.aar` (ONNX Runtime linked in → one `.so`, smaller APK), or `sherpa-onnx-v2.0.1-android.tar.bz2` unpacked into `app/src/main/jniLibs/arm64-v8a/`.

### 1.2 Fixed 3-second buffers are the wrong segmentation

Whisper on arbitrary 3 s slices cuts words in half and produces garbled, non-overlapping fragments, and it re-transcribes the same partial word at every boundary. Correct pipeline:

```
AudioRecord 16 kHz mono PCM16
  → 512-sample frames (32 ms) as FloatArray in [-1,1]
  → Silero VAD
      speech start → open utterance, keep 0.3 s pre-roll
      silence ≥ 0.5 s → close utterance, keep 0.3 s post-roll
      hard cap 30 s (force close; prevents a monologue from blocking the pipeline)
  → utterance (usually 1–10 s)
      ├─ speaker embedding → label
      └─ Whisper → text
```

This yields whole sentences, one ASR call per utterance, and a natural unit for both diarization and the transcript row.

### 1.3 A cosine threshold of 0.75 is not portable

`0.75` is meaningless without naming the embedding model — every embedding space has a different similarity distribution (TitaNet vs ERes2Net vs ResNet34 behave differently, and cosine on un-normalized vs L2-normalized vectors differs too). Plan instead:

- L2-normalize embeddings, compare against **running centroids** (not single vectors),
- start at `newSpeakerThreshold = 0.62`, `minSpeechForEnrollment = 0.6 s`, and **calibrate on recorded test clips** in M3 (sweep 0.50–0.80, report false-merge vs false-split),
- **two-stage labeling:** fast incremental labeling for the live UI, then an optional **whole-session re-cluster** (`OfflineSpeakerDiarization`, `numClusters = -1`) at Stop that corrects early mistakes and updates the DB; the UI marks the transcript "refined".

Known limitation to accept up front: this pipeline cannot split **overlapping** speech, and reliability degrades past ~4–6 speakers.

### 1.4 Storage: direct `java.io` to `Documents/` fails on Android 10+

Scoped storage blocks it. Export through **`MediaStore`** (`RELATIVE_PATH = "Documents/MeetingNotes"`, `contentResolver.openOutputStream`) or SAF. Keep the current session audio as a WAV in app-private storage so a session can be **re-processed** after threshold tuning — that's the main debugging lever for diarization.

---

## 2. Target architecture

```
app/
  data/
    db/            Room: SessionEntity, SegmentEntity, SpeakerEntity, DAOs, migrations
    audio/         AudioRecordSource (frames), WavWriter, AudioFocusGuard
    stt/           SherpaVad, WhisperTranscriber   (domain interfaces implemented here)
    speaker/       EmbeddingExtractor, SpeakerClusterer (online), SessionRefiner (offline)
    export/        TranscriptExporter (txt/markdown → MediaStore)
    prefs/         DataStore: model paths, thresholds, speaker display names
  domain/
    model/         Utterance, TranscriptSegment, SpeakerProfile, SessionSummary
    pipeline/      UtteranceSegmenter, Transcriber, SpeakerTagger  (pure interfaces)
    usecase/       StartSession, StopSession, ExportSession, RenameSpeaker
  service/
    RecordingService.kt    foreground service + notification, owns AudioRecord thread
    PipelineOrchestrator.kt bounded Channel → single worker (ASR/embed serialized)
  ui/
    MainScreen.kt, SessionListScreen.kt, TranscriptScreen.kt, SettingsSheet.kt
    MainViewModel.kt  (StateFlow<RecordingUiState>, StateFlow<List<TranscriptSegment>>)
  native-libs/   jniLibs/arm64-v8a/*.so
  assets/models/ whisper-*, silero_vad.onnx, pyannote-segmentation, speaker-embedding
```

Single Gradle module for v1, but the `domain` interfaces keep it split-ready. No DI framework beyond a small manual container (Koin/Hilt is optional polish, not needed to ship).

**Concurrency contract (this is what keeps the UI from freezing):**

- AudioRecord runs on a dedicated `THREAD_PRIORITY_AUDIO` thread — never on the main thread and never on `Dispatchers.Default`.
- Frames → `Channel<FloatArray>(capacity = 64, onBufferOverflow = DROP_OLDEST)`.
- **One** inference worker consumes utterances sequentially (ASR and embedding share one ONNX runtime thread pool; parallel calls on 2–4 cores cause thermal throttle and worse latency).
- UI observes `StateFlow` only. No model object, `FloatArray`, or ONNX handle ever crosses into Compose state.
- Drop-policy is explicit and logged: if inference falls behind, drop audio frames and show "falling behind" in the UI rather than growing memory until OOM.

---

## 3. Data model (Room)

```kotlin
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,              // UUID
    val startedAt: Long,
    val endedAt: Long?,
    val title: String,
    val refined: Boolean = false,            // re-clustered after stop
    val audioPath: String?                   // session WAV, app-private
)

@Entity(tableName = "speakers", primaryKeys = ["sessionId", "speakerId"])
data class SpeakerEntity(
    val sessionId: String,
    val speakerId: Int,                      // 0,1,2… internal
    val label: String,                       // "Person 1", user-renamable to "Dana"
    val centroid: String                     // FloatArray as Base64/CSV, for refinement reuse
)

@Entity(tableName = "segments", indices = [Index("sessionId")])
data class SegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val startMs: Long,                       // offset from session start
    val endMs: Long,
    val speakerId: Int,
    val text: String,                        // English (translated if translate=true)
    val textOriginal: String? = null,         // optional: source language if task=transcribe
    val avgLogProb: Float? = null            // confidence, for "low confidence" styling
)
```

Export format (MediaStore `Documents/MeetingNotes/2026-11-10_1430_Standup.md`):

```
--- Meeting Note Transcript (2026-11-10 14:30) ---
Duration: 42m 07s · Speakers: 3 · On-device (whisper tiny.en, int8)

[00:04] Dana: Let's go over the updates.
[00:08] Person 2: I've completed the offline speech module.
```

---

## 4. Models to bundle (all offline, all in `assets/`)

All four model URLs were HEAD-checked and return **200**; sizes are confirmed after download in M0.

| Role | Model | Exact URL | Approx size |
|---|---|---|---|
| ASR (English) | `sherpa-onnx-whisper-tiny.en` int8 | `.../releases/download/asr-models/sherpa-onnx-whisper-tiny.en.tar.bz2` | ~40–45 MB |
| VAD | `silero_vad.onnx` | `.../releases/download/asr-models/silero_vad.onnx` | ~2 MB |
| Diarization segmentation | `sherpa-onnx-pyannote-segmentation-3-0` | `.../releases/download/speaker-segmentation-models/sherpa-onnx-pyannote-segmentation-3-0.tar.bz2` | ~6 MB |
| Speaker embedding | `nemo_en_titanet_small.onnx` | `.../releases/download/speaker-recongition-models/nemo_en_titanet_small.onnx` | ~20–40 MB |

Runtime native libs: `sherpa-onnx-2.0.1.aar` (§1.1). No multilingual/translate model in this build.

**License check before shipping (M5):** sherpa-onnx is Apache-2.0 and Whisper MIT; record the exact license of the Silero VAD weights, the pyannote segmentation model card and the NVIDIA NeMo TitaNet weights in `THIRD_PARTY.md`. Don't assume — read each model card.

**Packaging rules that will otherwise bite:**

- `androidResources { noCompress += listOf("onnx", "bin") }` — compressed assets can't be handed to the native layer as a path.
- Copy assets → `filesDir/models/` on first launch (one-time, with progress), then pass real file paths to sherpa-onnx. Avoids double-bundling and lets models be swapped in Settings.
- `abiFilters += "arm64-v8a"` only (single APK, modern phones, ~half the native size). Add `armeabi-v7a` only if the target device is old.
- R8: `-keep class com.k2fsa.sherpa.onnx.** { *; }` and keep the JNI entry classes.

Expected release APK: **~100–150 MB** with tiny.en (the plan's 80–120 MB estimate is optimistic because two ONNX libs ride along).

---

## 5. Build stages (internal gates, single-pass delivery)

Agreed delivery model: **build the whole pipeline in one pass** and hand over one working APK. The stages below are internal gates — each must pass before I move to the next — not separate handovers. Each gate is reported pass/fail explicitly.

**M0 — Skeleton that builds and launches (no audio).**
Gradle wrapper + AGP/Kotlin/Compose, `compileSdk 36`, `minSdk 26`, target 36, sherpa-onnx native libs in `jniLibs`, empty Compose screen, manual DI container.
*Accept:* `assembleDebug` succeeds; APK installs and opens on the `android-37.0` emulator; native lib loads (`System.loadLibrary` probe screen reports sherpa-onnx version).

**M1 — Capture + VAD + WAV.**
`RecordingService` (foreground, `microphone` type), runtime permission flow, frame loop, Silero VAD, live level meter + "speech detected" state, session WAV written.
*Accept:* 60 s recording survives screen-off and app-background; WAV opens and replays; VAD start/stop boundaries visible in logcat; UI stays at 60 fps (verify with `Choreographer`/jank log, not by feel).

**M2 — Whisper transcription.**
Utterance ASR on the inference worker, transcript rows in `LazyColumn` with auto-scroll, per-utterance latency logged (RTF), "falling behind" degradation path.
*Accept:* 2-minute spoken sample yields coherent sentences (not 3 s fragments); steady-state latency ≤ 3 s/utterance on the emulator; no ANR; RTF recorded for tiny.en and base.

**M3 — Speaker labeling.**
Embedding per utterance, online centroid clustering, "Person N" labels, rename, whole-session refinement on Stop.
*Accept:* two-speaker test clip labeled correctly on ≥ 85 % of utterances after calibration sweep; three-speaker clip does not collapse to two; thresholds documented with the sweep results.

**M4 — Persistence + export.**
Room wiring, session list, reopen a past transcript, txt/markdown export to `Documents/MeetingNotes`, speaker names persisted per session.
*Accept:* kill the process mid-session → recorded segments are recoverable; exported file readable from Files app; export works on API 30+ without storage permission.

**M5 — Release APK.**
R8 + keep rules, signed release build, arm64 only, first-launch model extraction with progress, FGS/battery notes, sideload instructions.
*Accept:* signed `app-release.apk` installs on a clean device/emulator, records a 10-minute session offline with airplane mode on, exports a transcript; measured APK size and peak RSS reported.

Rough effort: M0 ½ day · M1 1 day · M2 1–2 days · M3 2–3 days (tuning-dominated) · M4 1 day · M5 1 day.

---

## 6. Android specifics from the plan worth keeping, and the gaps to close

Keep: permissions list, FGS with sticky notification, Room schema spirit, Compose `LazyColumn` transcript, single-APK sideload.

Add (easy to miss, all mandatory on modern Android):

- `<service android:foregroundServiceType="microphone" android:exported="false">` + `FOREGROUND_SERVICE_MICROPHONE`; on API 34+ the mic FGS must be started while the app is **visible** (start from the button, never from a background receiver).
- Runtime `POST_NOTIFICATIONS` (API 33+), plus a graceful path when it's denied (FGS still runs, notification hidden).
- Audio focus request — the recorder should survive a phone call, and resume after it.
- `START_STICKY` + persisted session id so a process kill doesn't orphan the DB row.
- Thermal/battery guard: throttle to one inference worker; optionally downgrade to `transcribe` without embeddings if `PowerManager.isPowerSaveMode`.
- `android:largeHeap` is **not** the fix for model loading; loading one model per role and reusing it is.

---

## 7. Open risks

| Risk | Impact | Mitigation |
|---|---|---|
| Model init + first inference slow on cold start | 5–15 s dead time before first text | load models in M1/M2 during "Preparing…" state on the service start; cache paths in DataStore |
| Emulator performance ≠ phone | RTF numbers misleading | treat emulator timings as smoke test only; re-measure on real hardware in M5 |
| Diarization collapses 3+ speakers | wrong labels | calibration sweep, centroids not single vectors, session refinement, expose "number of speakers" manual override |
| Overlapping speech | unseparated labels | documented limitation; no fix without a separation model |
| Translation (out of scope) | — | English-only decision: no translate model, `task = "transcribe"`, `language = "en"`. Adding it later = swap to multilingual base (~+100 MB, ~2–3× slower). |
| 150 MB APK / slow install | UX | arm64-only, int8 models, model picker in Settings |
| Room + long sessions | slow queries | index `sessionId`, paginate transcript, write in batches of N segments |

---

## 8. Verification policy (no emulator can prove a phone's performance)

- Each stage gate verifies on the `android-37.0` emulator (virtual mic = host mic) with **recorded test clips** pushed via `adb`, so ASR/diarization results are reproducible rather than dependent on someone talking into the laptop.
- Every milestone states its own acceptance criteria (§5) and I report pass/fail against them honestly, including "not tested on hardware".
- M5 requires a real device for the final claims; I'll list exact measurements for the user to run if no device is attached.
