# Meeting Notes — offline Android meeting note-taker (Odia + English)

Records a meeting, transcribes it **entirely on the device**, stores it locally and exports a
Markdown transcript. No `INTERNET` permission is declared, so nothing can leave the phone.

- Kotlin + Jetpack Compose (Material 3), Room, coroutines
- **Shruti Odia int8** (51.4 MB) for speech-to-text, via `sherpa-onnx` 2.0.1's **Moonshine API**
  (prebuilt JNI, no NDK build). One pack covers Odia, English and the two mixed: Odia words come
  out in Odia script, English words in Latin script.
- **Silero VAD** for utterance segmentation
- **NeMo TitaNet-small** (40.2 MB) speaker embeddings + centroid clustering for live "Person N"
  labels, plus a whole-session re-cluster pass at stop; speakers are renameable per session
- `minSdk 26`, `targetSdk 36`, **arm64-v8a** release APK, ~122 MB

## Build

```bash
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
./gradlew :app:assembleDebug      # debug: arm64-v8a + x86_64 (emulator)
./gradlew :app:assembleRelease    # release: arm64-v8a only, minified, signed
```

Outputs land in `app/build/outputs/apk/`. Release signing reads `keystore.properties`
(untracked; a local `release.keystore` is already generated — change it before distributing).

There is no NDK/CMake step. Native code arrives as the vendored `app/libs/sherpa-onnx-2.0.1.aar`
(downloaded from the sherpa-onnx GitHub release — it is **not** published to Maven Central).

## Install

```bash
adb install -r dist/MeetingNotes-1.2-odia-arm64.apk
```

Or copy the APK to the phone, allow "install unknown apps" for the file manager, and open it.

## How it works

```
AudioRecord (16 kHz mono PCM16, VOICE_RECOGNITION)
  └─ reader thread ──► Channel<FloatArray>(128, drop-oldest) ──► WAV file on disk
        └─ Silero VAD (512-sample frames)
              speech onset ─► accumulate, 0.5 s min silence closes, 20 s hard cap
              └─ Channel<PendingUtterance>(16)
                    └─ single inference worker
                          ├─ Shruti Odia (Moonshine) → Odia/English mixed text
                          └─ TitaNet-small embedding → SpeakerTagger (Person N)
                                └─ ordered DB writer → Room → StateFlow → Compose
```

Three stages exist so slow inference can never stall capture: the microphone thread only reads
into a bounded channel, and if inference falls behind you get a visible "Falling behind" status
instead of growing memory.

The 20 s VAD cap matters for this model: an unsplit longer utterance makes the pack repeat itself.

The session WAV is kept in app-private storage (`files/sessions/<id>.wav`) so a meeting can be
re-processed after tuning, without re-recording it.

## Verified

| Check | Result |
|---|---|
| `:app:assembleDebug` / `:app:assembleRelease` | pass (AGP 8.13.2, Kotlin 2.2.21, KSP, Room 2.7.2, R8) |
| Release APK | **82.3 MB** (`86,312,610` bytes), arm64-v8a only, signed, native libs stored uncompressed |
| Shruti Odia pack (bundled files, desktop sherpa-onnx 2.0.1) | 7.31 s test speech → `let s go over the updates i have finished the offline speech module and the speaker labels work` — every word correct |
| Pack load / decode (desktop, 2 threads) | 1.58 s load, 0.35 s for 7.31 s audio → RTF **0.048** |
| Silero VAD (bundled file) | splits that speech into 2 utterances at 0.07 s / 1.61 s and 2.47 s / 4.10 s |
| **Android runtime (UI, mic, DB, export)** | **not run** — emulator needs a hypervisor driver, no phone attached |

Full evidence, commands and the exact gap: `docs/VERIFICATION.md`. Reproduce the model check with
`python scripts/shruti_smoke.py` after `powershell -File scripts/make-test-wav.ps1`.

## Deliverable

`dist/MeetingNotes-1.2-odia-arm64.apk` (127.5 MB, versionCode 3), SHA-256
`715df21334204b7398a8483a7674a0b7b37820b71a5f50da0bcf60b8418eeebc` (also in
`dist/SHA256SUMS.txt`), signed with the local `release.keystore` (`CN=Meeting Notes`).
Regenerate with `./gradlew :app:assembleRelease`.

`dist/MeetingNotes-1.1-odia-arm64.apk` (82 MB) is the previous build without speaker
diarization; `dist/MeetingNotes-1.0-arm64.apk` (168 MB) is the original English-only
Whisper build. Both are kept only for comparison.

## Known limitations

- **The transcript is not translated.** Odia speech is written in Odia script, English speech in
  Latin script, mixed exactly as spoken. Turning that into English prose needs a translation model
  (≥ 75 MB quantised, ~258 MB for IndicTrans2) which does not fit alongside the pack under 120 MB.
- **Speaker labels are auto-detected, not verified.** TitaNet-small + centroid clustering
  handles typical meetings, but overlapping speech is not separated and accuracy degrades
  past ~4–6 speakers. Labels are per-session and renameable; the whole-session re-cluster
  at stop fixes most early mistakes.
- **No punctuation or capitalisation** in the model's output; lines are as the decoder emits them.
- The Odia sherpa-onnx build is a *marked exception* in the vendor's own report: versus their
  reference engine it scores +1.82 WER (Odia script) and +2.37 (romanised) on DiarBench.
- Reliability drops with heavy background noise and overlapping speech; one utterance gets one line.
- No measured phone RTF yet. Desktop RTF is 0.048; expect slower on a phone, and the model needs
  ~190 MB of RAM while loaded.
- The recording foreground service and the UI live in one process: if Android kills the process,
  the current session stops (already-written segments survive).

## Permissions

`RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`,
and `WRITE_EXTERNAL_STORAGE` capped at API 28 for legacy export.

## Third-party components

| Component | License |
|---|---|
| sherpa-onnx 2.0.1 | Apache-2.0 |
| Shruti Odia (Udgam Labs) | Apache-2.0 |
| Cactus Whistle (base model) | Apache-2.0 |
| Silero VAD | MIT (see model card) |

Compliance notes and the exact model files are listed in `docs/VERIFICATION.md`.
