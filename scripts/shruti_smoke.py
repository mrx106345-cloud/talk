"""Transcribe a WAV with the bundled Shruti Odia pack, using the same sherpa-onnx Moonshine
configuration the app uses.

    powershell -ExecutionPolicy Bypass -File scripts/make-test-wav.ps1   # once, makes test-speech.wav
    python scripts/shruti_smoke.py

Requires: pip install sherpa-onnx numpy
"""

import time
import wave

import numpy as np
import sherpa_onnx

PACK = "app/src/main/assets/models/shruti-odia"
WAV = "test-speech.wav"


def read_wav(path):
    with wave.open(path, "rb") as w:
        assert w.getframerate() == 16000, f"expected 16 kHz, got {w.getframerate()}"
        raw = w.readframes(w.getnframes())
    return np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0


def main():
    samples = read_wav(WAV)

    started = time.time()
    recognizer = sherpa_onnx.OfflineRecognizer.from_moonshine(
        preprocessor=f"{PACK}/preprocess.onnx",
        encoder=f"{PACK}/encode.onnx",
        uncached_decoder=f"{PACK}/uncached_decode.onnx",
        cached_decoder=f"{PACK}/cached_decode.onnx",
        tokens=f"{PACK}/tokens.txt",
        num_threads=2,
        decoding_method="greedy_search",
        debug=False,
    )
    load = time.time() - started

    stream = recognizer.create_stream()
    stream.accept_waveform(16000, samples)
    started = time.time()
    recognizer.decode_stream(stream)
    decode = time.time() - started

    text = stream.result.text.strip()
    seconds = len(samples) / 16000
    print(f"load {load:.2f}s | decode {decode:.2f}s for {seconds:.2f}s audio | RTF {decode / seconds:.3f}")
    print(f"TEXT: {text!r}")
    assert text, "empty transcript"


if __name__ == "__main__":
    main()
