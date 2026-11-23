"""Check that the bundled Silero VAD splits speech the way the app expects.

    powershell -ExecutionPolicy Bypass -File scripts/make-test-wav.ps1
    python scripts/vad_smoke.py

Uses the same threshold/window/cap settings as SileroVadSegmenter, so a change in numbers here
means the app's segmentation behaviour changed too.
"""

import array
import os
import wave

import sherpa_onnx

MODELS = "app/src/main/assets/models"
WAV = "test-speech.wav"


def read_wav(path):
    wav = wave.open(path)
    rate = wav.getframerate()
    pcm = array.array("h")
    pcm.frombytes(wav.readframes(wav.getnframes()))
    return rate, [s / 32768.0 for s in pcm]


rate, samples = read_wav(WAV)

config = sherpa_onnx.VadModelConfig()
config.silero_vad.model = os.path.join(MODELS, "silero_vad.onnx")
config.silero_vad.threshold = 0.5
config.silero_vad.min_silence_duration = 0.5
config.silero_vad.min_speech_duration = 0.25
config.silero_vad.max_speech_duration = 20.0  # empirically split below the model's repeat limit
config.silero_vad.window_size = 512
config.sample_rate = rate

vad = sherpa_onnx.VoiceActivityDetector(config, buffer_size_in_seconds=30)
for start in range(0, len(samples) - 512, 512):
    vad.accept_waveform(samples[start:start + 512])
vad.flush()

segments = []
while not vad.empty():
    segments.append((round(vad.front.start / rate, 2), round(len(vad.front.samples) / rate, 2)))
    vad.pop()

print(f"audio {len(samples) / rate:.2f}s -> {len(segments)} segment(s) (start_s, dur_s): {segments}")
assert segments, "VAD found no speech in the test clip"
