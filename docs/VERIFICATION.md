# Verification record

Date: 2026-11-10 · Host: `C:\Users\user\Desktop\talk` (Windows, JDK 17.0.3, Android SDK 34/36/37,
build-tools 36.0.0, AGP 8.13.2, Gradle 8.14.3, Kotlin 2.2.21)

Build 1.1-odia replaces the English Whisper engine with the Shruti Odia pack, which is what makes
the APK fit the 120 MB limit.

## Passed

| Check | Evidence |
|---|---|
| Release build + R8/Resource shrinking | `./gradlew :app:assembleRelease` → `BUILD SUCCESSFUL in 10s` |
| Release APK size | **82.31 MB** = `86,312,610` bytes (`dist/MeetingNotes-1.1-odia-arm64.apk`) |
| Signature | `apksigner verify --print-certs` → `CN=Meeting Notes`, SHA-256 `0f63fc72…d5377d8b`, same key as 1.0 |
| Version | `aapt2 dump badging` → `versionCode=2`, `versionName=1.1-odia` |
| ABI set | only `lib/arm64-v8a/*.so` in the release APK |
| Native libs stored uncompressed | `libonnxruntime.so` 21.22 MB, `libsherpa-onnx-jni.so` 4.40 MB, `c-api` 4.10 MB, `cxx-api` 0.26 MB — all stored (0 % compression) for `dlopen` |
| Models embedded | Shruti Odia pack 51.39 MB (`cached_decode` 31.28, `encode` 18.73, `preprocess` 0.87, `uncached_decode` 0.40, `tokens` 0.11) + Silero VAD 0.61 MB |
| No stale models | no `whisper`/`titanet` entry remains in the APK |
| Manifest | `minSdkVersion=26`, `targetSdkVersion=36`, `foregroundServiceType=0x80` (microphone) on `RecordingService` |
| Permissions | RECORD_AUDIO, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE, POST_NOTIFICATIONS, WRITE_EXTERNAL_STORAGE (maxSdk 28) |
| Shruti Odia pack (bundled files) | 7.31 s synthesized speech (16 kHz mono) → `let s go over the updates i have finished the offline speech module and the speaker labels work` — all 18 words correct |
| Pack load / decode cost | `sherpa-onnx` 2.0.1 Python wheel, `from_moonshine`, 2 threads: 1.58 s load, 0.35 s decode, **RTF 0.048** |
| Silero VAD (bundled file) | same WAV, 512-sample windows → 2 speech segments at 0.07 s / 1.61 s and 2.47 s / 4.10 s, identical to the 1.0 build |

The model check used the same engine and the same five ONNX files the app ships, through the same
`OfflineMoonshineModelConfig` fields. It proves the pack is complete and correctly configured; it
does not prove the Android JNI path, which still needs a device.

Reproduce:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/make-test-wav.ps1
python scripts/shruti_smoke.py   # ASR: text + RTF
python scripts/vad_smoke.py      # segmentation boundaries
```

## Size budget (why the engine changed)

| | 1.0 (English Whisper) | 1.1-odia (Shruti) |
|---|---|---|
| ASR model | 103.5 MB (tiny.en int8 encoder + decoder + tokens) | 51.4 MB (Odia pack) |
| Speaker model | 40.2 MB (TitaNet) | — (removed for size) |
| Native libs | 30.0 MB | 30.0 MB |
| **APK** | **168 MB** | **82.3 MB** |

Shruti Odia is a 55M-parameter Whistle-derived encoder/decoder quantised to W4A8; the Whisper
tiny.en int8 decoder alone is 89.8 MB. TitaNet was dropped because 51.4 + 40.2 + 30.0 already
lands at ~122 MB before dex and resources.

## Not verified — no Android runtime available

The installed emulator AVD (`Medium_Phone_API_37.0`) cannot boot on this machine:

```
ERROR | x86_64 emulation currently requires hardware acceleration!
CPU acceleration status: Android Emulator hypervisor driver is not installed on this machine
```

No physical device is attached (`adb devices` empty). Consequently these were **not** exercised:

- app launch, Compose UI, permission prompts
- `AudioRecord` capture on a device, foreground-service lifecycle and notification
- Room persistence, ordered writer, post-session refinement (now a no-op: embeddings are `null`)
- MediaStore export to `Documents/MeetingNotes`
- Odia transcription quality on real human voices, and the phone's RTF / memory
- behaviour when the model is resident for a long meeting (~190 MB RSS while loaded)

Installing the emulator hypervisor driver needs administrator rights and is not something to
change on this machine without the user's approval. The remaining check is a 2-minute manual run
on the target phone (see README → Install).

## Compile-time findings worth keeping

- Shruti packs load through **Moonshine**, not Whisper: `OfflineMoonshineModelConfig(preprocessor,
  encoder, uncachedDecoder, cachedDecoder)` + `tokens`; do not set an 80-mel `FeatureConfig`
  (the pack carries its own `preprocess.onnx` frontend).
- Do not feed unsplit audio longer than ~20 s: the pack starts repeating itself, which is why the
  VAD `maxSpeechDuration` is 20 s.
- `stream.acceptWaveform(samples, sampleRate)` — samples first, sample rate second.
- `Vad` / `OfflineRecognizer` accept a nullable `AssetManager`; the app passes `null` and real file
  paths extracted to `filesDir`.
- Python binding: the result lives on the stream (`stream.result.text`), there is no
  `recognizer.get_result`.
- Newest AndroidX (core-ktx 1.19+, Compose UI 1.12+) requires AGP 9.1 + compileSdk 37; this project
  is pinned to the last set that works with AGP 8.13 / compileSdk 36.

## Model provenance

| File | Source | License |
|---|---|---|
| `or/sherpa-onnx/{preprocess,encode,cached_decode,uncached_decode}.onnx`, `tokens.txt` | `huggingface.co/udgamlabs/shruti-onnx` | Apache-2.0 |
| `silero_vad.onnx` | `github.com/k2-fsa/sherpa-onnx` releases | MIT |

Vendor-reported caveat for this language: the Odia sherpa-onnx build is a marked exception in
Udgam Labs' own comparison against their reference engine — +1.82 WER on Odia script and +2.37 on
romanised DiarBench, and 34.8 % Latin characters in output (code-switching preserved).
