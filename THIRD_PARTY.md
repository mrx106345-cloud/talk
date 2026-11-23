# Third-party components

All components below ship inside the APK and are used unmodified.

| Component | Version | License | Source |
|---|---|---|---|
| sherpa-onnx (Kotlin/JNI runtime, VAD, ASR, speaker embedding) | 2.0.1 | Apache-2.0 | github.com/k2-fsa/sherpa-onnx releases (`app/libs/sherpa-onnx-2.0.1.aar`) |
| Shruti Odia ASR pack (preprocess/encode/decoders/tokens) | — | Apache-2.0 (Udgam Labs) | github.com/k2-fsa/sherpa-onnx release assets |
| Cactus Whistle (base architecture of Shruti) | — | Apache-2.0 | model card of Shruti Odia |
| Silero VAD (`silero_vad.onnx`) | — | MIT | github.com/snakers4/silero-vad |
| NVIDIA NeMo TitaNet-S speaker embedding (`nemo_en_titanet_small.onnx`) | — | NeMo Toolkit license (Apache-2.0) | github.com/k2-fsa/sherpa-onnx speaker-models release; NVIDIA NGC `nemo/titanet_small` |

Notes:

- TitaNet-S is covered by the NeMo Toolkit license (Apache-2.0); the ONNX conversion is
  published by the sherpa-onnx project.
- The Shruti Odia sherpa-onnx build is a marked exception in the vendor's own report:
  versus their reference engine it scores +1.82 WER (Odia script) and +2.37 (romanised)
  on DiarBench.
- No other third-party model or binary is bundled. There is no `INTERNET` permission.
