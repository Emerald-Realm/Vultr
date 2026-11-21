# Text-to-speech models: verified sources

Checked on 21 November 2026. The download sizes come from HTTP responses. The other facts come from the upstream pages.

| Model | File to download | Size | Licence | Android runtime |
| --- | --- | --- | --- | --- |
| Kokoro-82M | https://huggingface.co/litert-community/Kokoro-82M/resolve/main/kokoro_int8_fp16.litertlm | 294,783,298 bytes | Apache 2.0 | MediaPipe `com.google.mediapipe:tasks-audio:1.2.2` (the version the official sample uses). The file has a custom fused-LSTM op, so the plain LiteRT interpreter cannot run it. All 54 voices are inside the file, including af_heart, af_bella, af_nicole, bf_emma and am_michael. A GPU file `kokoro_int8_gpu_fp16.litertlm` also exists. Sample: google-ai-edge/mediapipe-samples, examples/text_to_speech/android. |
| Phonon 31M (gradium/phonon-31m-en) | model.q8.gguf, tokenizer.json, config.json, voices/*.safetensors | model 64,512,352 bytes; tokenizer 277,967 bytes | Apache 2.0 (weights and voices); runtime MIT or Apache 2.0 | No Gradle package. Build `libptts_ffi.so` from github.com/gradium-ai/xn-ptts with cargo-ndk, call it through JNA (`net.java.dev.jna:jna:5.17.0@aar`) with the PhononTTS.kt wrapper. 24 kHz mono. 37 English preset voices; the list with IDs and Ogg samples is at huggingface.co/gradium/phonon-voices (voices.jsonl). Do not use the 40M models (CC BY-NC 4.0). |
| Piper en_US-lessac-high | https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-high.tar.bz2 | 115,545,841 bytes (raw .onnx from rhasspy: 113,895,201 bytes) | Voice: MIT per rhasspy/piper-voices (check the MODEL_CARD for dataset attribution). sherpa-onnx: Apache 2.0 | sherpa-onnx. It is not on Maven Central. Raven uses sherpa-onnx-1.13.8.aar (50.1 MB, all ABIs) from GitHub. Version 2.x removed the built-in espeak-ng front end, so Piper produced no audio with it; 1.13.8 was tested on 2026-11-21 and speaks. |
| Android system voices | none | none | depends on the engine | `android.speech.tts.TextToSpeech`; the manifest already declares the TTS_SERVICE query. |

On this Mac, Rust (`~/.cargo/bin/cargo`) and NDK 27.1.12297006 are installed, so the Phonon library can be built locally.

## Building the native libraries

Neither native library is stored in git. Before a build that should include all voices, run both scripts:

```bash
./scripts/fetch_tts_libraries.sh
```

```bash
./scripts/build_phonon.sh
```

The first script downloads the sherpa-onnx library and checks its SHA-256. The second builds `libptts_ffi.so` from gradium-ai/xn-ptts at commit `c81eca4` for arm64-v8a and x86_64. If the Phonon library is missing, the app still builds, and Phonon voices say that they are not included.
