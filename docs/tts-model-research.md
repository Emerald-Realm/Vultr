# Text-to-speech models: verified sources

## Decision, 1 January 2027: one model

Raven offers one voice model, Phonon 31M, with ten voices: five female and five male. It replaces the mix of Phonon, three Piper models and phone voices, because that list was hard to use. The newer models of December 2026 were compared with it. The limits were 100 MB, at least five female and five male voices in American and British English, and a license that allows this use.

| Model | Result |
| --- | --- |
| [Phonon 31M](https://huggingface.co/gradium/phonon-31m-en) | Stays. 68 MB with ten voices, Apache 2.0. |
| [Kitten TTS 2 Mini](https://huggingface.co/KittenML/kitten-tts-2-mini) | No British voices, and only four male voices. |
| [NeuTTS Mini 1](https://huggingface.co/neuphonic/neutts-mini-1) | Its own license, and a gated download. |
| [Pokka Mini](https://huggingface.co/bgub/pokka) | 143 to 162 MB. |
| [tiny-voca](https://github.com/n4ze3m/tiny-voca), LinnetTTS | Two voices each. |
| Supertonic 3 | About 400 MB in its full form. |

The engine moved from commit `c81eca4` to version 0.10.2 (`17250de`). `scripts/phonon-shared-model.patch` adds `ptts_fork`, which lets several readers share one loaded model. Raven uses one reader for each processor core, four at most. Each reader works on one thread.

| Where | Before | Now |
| --- | --- | --- |
| Raven on the `Raven_Test` emulator | 126 characters a second | 326 characters a second |
| A chapter of 25,000 characters on the emulator | 199 s | about 80 s |
| The helper on an Apple silicon Mac, 6,240 characters | 307 characters a second, one reader | 526 characters a second, four readers |

The chapter goal of 1 minute is not reached on the emulator. Piper reached it (57 to 60 s), but its eight voices need three downloads of 204 MB together, only one of them is British, and it needs a second engine.

The sections below are the record of the earlier research.

## Sources, 21 November 2026

Checked on 21 November 2026. The download sizes come from HTTP responses. The other facts come from the upstream pages.

| Model | File to download | Size | Licence | Android runtime |
| --- | --- | --- | --- | --- |
| Phonon 31M (gradium/phonon-31m-en) | model.q8.gguf, tokenizer.json, config.json, voices/*.safetensors | model 64,512,352 bytes; tokenizer 277,967 bytes | Apache 2.0 (weights and voices); runtime MIT or Apache 2.0 | No Gradle package. Build `libptts_ffi.so` from github.com/gradium-ai/xn-ptts with cargo-ndk, call it through JNA (`net.java.dev.jna:jna:5.17.0@aar`) with the PhononTTS.kt wrapper. 24 kHz mono. 37 English preset voices; the list with IDs and Ogg samples is at huggingface.co/gradium/phonon-voices (voices.jsonl). Do not use the 40M models (CC BY-NC 4.0). |
| Android system voices | none | none | depends on the engine | `android.speech.tts.TextToSpeech`; the manifest already declares the TTS_SERVICE query. |

On this Mac, Rust (`~/.cargo/bin/cargo`) and NDK 27.1.12297006 are installed, so the Phonon library can be built locally.

## Building the native libraries

The native library is not stored in git. Before a build that should include the voices, run this script:

```bash
./scripts/build_phonon.sh
```

The script builds `libptts_ffi.so` from gradium-ai/xn-ptts at a pinned commit for arm64-v8a and x86_64. If the Phonon library is missing, the app still builds, and Phonon voices say that they are not included.

## Models removed on 22 November 2026

Before 29 November 2026, Raven offered only Phonon. Kokoro made audio at about real time on test devices, 8 times slower than Phonon, and its file is 295 MB. Piper offered one voice at 132 MB. The app deletes either model if an earlier version installed it.

## Emulator benchmark, 29 November 2026

Goal: make a typical chapter of about 25,000 characters (about 23 minutes of audio) in under 1 minute. That needs about 420 characters a second.

Setup: emulator `Raven_Test` (Android 15, arm64, 4 cores) on an Apple M1 Mac. Every model read the same 4,975 characters from the test book. Phonon ran inside Raven. The other models ran in the official sherpa-onnx command-line program (v2.0.3 for Supertonic and Pocket TTS, v1.13.8 for the models that need espeak). Phones are slower or faster than this emulator, so compare the models with each other, not with a phone.

| Model | Size on disk | Time, 1 engine, 2 threads | Characters a second | Estimated chapter time |
| --- | --- | --- | --- | --- |
| Piper lessac medium (VITS) | 79 MB | 14.6 s | 340 | 74 s |
| Piper, 2 engines at once | 79 MB | 16 s for twice the text | 640 | 39 s |
| Supertonic 3 int8, 2 steps, 2 engines at once | 145 MB | 29 s for twice the text | 345 | 73 s |
| Supertonic 3 int8, 2 steps | 145 MB | 23.9 s | 208 | 120 s |
| Matcha (LJSpeech) with Vocos | 151 MB | 24.6 s | 202 | 124 s |
| Phonon 31M (current, in Raven) | 66 MB | Chapter 2: 199 s | 145 | 199 s, measured |
| Supertonic 3 int8, 5 steps (default) | 145 MB | 53.3 s | 93 | 269 s |
| Pocket TTS int8, 2 steps | 212 MB | 58.2 s | 85 | 294 s |
| Kitten nano 0.8 int8 | 45 MB | 72.7 s | 68 | 368 s |
| Kitten mini 0.8 | 102 MB | 120.1 s | 41 | 610 s |

Findings:

- Only Piper reaches the target, and only with 2 engines at once. Four single-thread engines gave the same total speed, so the emulator's 4 cores were full.
- Phonon cannot run 2 engines usefully on 4 cores. One engine already uses about 3 cores.
- 4 threads in one engine was slower than 2 threads for Phonon, Supertonic and Pocket TTS.
- Supertonic's `--speed` setting did not change the length of its audio in sherpa-onnx v2.0.3.
- The lessac Piper voice is trained on Blizzard 2013 data under a research-only license, so Raven must not ship it. Other Piper voices have the same design and speed. Check each voice's dataset license before you ship it.
- 30-second listening samples of each model are in `artifacts/voice-samples-2026-11-29/` in the Raven folder (outside this repository).

## Piper voices in Raven, 29 November 2026 to 1 January 2027

Raven offered three Piper models, run by the sherpa-onnx 1.13.8 Android library. The user chose bryce, libritts and cori. Each model is a separate download from the sherpa-onnx copies on Hugging Face (`csukuangfj/vits-piper-*`), because those files carry the metadata that sherpa-onnx needs.

| Model | Download | Voices in Raven | Data license | Credit needed |
| --- | --- | --- | --- | --- |
| en_US-bryce-medium | 63 MB | Bryce | Public domain | No |
| en_GB-cori-medium | 63 MB | Cori | CC BY 4.0 | Yes: Cori Samuel, LibriVox |
| en_US-libritts_r-medium | 78 MB | Ava, Nora, Lena, Owen, Ezra, Cole | CC BY 4.0 | Yes: LibriTTS-R, Google and LibriVox readers |

The Piper model code is MIT. The sherpa-onnx library is Apache 2.0.
The high versions of libritts and cori were 6 to 7 times slower than the medium versions (about 100 s for 5,091 characters with 2 threads, against 14 to 19 s). A chapter would take about 4 to 5 minutes, so Raven uses the medium versions. Raven does not use en_US-libritts-high.

The six LibriTTS-R speakers (numbers 3, 7, 10, 20, 22 and 30 of 904) were picked by average pitch from the first 40 speakers: three below 105 Hz and three above 190 Hz.

Piper needs espeak-ng pronunciation data. Raven shipped an English-only copy (0.8 MB, in `assets/piper/espeak-ng-data`) instead of the full 19 MB folder.

### In-app timing

Chapter 2 of the test book (25,042 characters) on `Raven_Test`. The time runs from the first audio to the finished chapter. The model load takes 1.5 to 4 s more.

| Setup | Owen (LibriTTS-R) | Memory of the app |
| --- | --- | --- |
| 1 engine, 4 lanes, 1 thread each (default) | 57 to 60 s | 550 MB |
| 4 engines, 1 thread each | 56 to 59 s | 1.36 GB |
| 2 engines, 2 threads each | 66 to 73 s | 620 MB |
| 3 engines, 1 thread each | 67 s | not measured |
| 2 engines, 1 thread each | 85 s | not measured |

A lane is one piece of text that is spoken at the same time as the others. With the default setup, the three voices took these times:

| Voice | Making time | Audio length | Times faster than real time |
| --- | --- | --- | --- |
| Owen | 60 s | 20.5 min | 20 |
| Cori | 66 s | 23.2 min | 21 |
| Bryce | 78 s | 30.6 min | 24 |

Bryce speaks slowly, so the same text gives more audio and takes longer to make. All three are 3 to 3.5 times faster than Phonon (199 s for the same chapter).

The command-line test gave about 600 characters a second for LibriTTS-R. Raven gives about 430, because the app also encodes AAC audio, draws its screens and holds other engines on the same 4 cores.
