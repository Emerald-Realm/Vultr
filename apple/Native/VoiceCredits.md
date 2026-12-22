# Offline narration

RavenVoice uses the [Phonon FFI](https://github.com/gradium-ai/xn-ptts/tree/c81eca41564989995c2a931c9a778e6dd6b1e66c) with its CPU backend selected on macOS. Phonon 31M English and its voice profiles are from [Gradium](https://huggingface.co/gradium/phonon-31m-en).

The Piper engine uses the static macOS libraries from [sherpa-onnx 1.13.8](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8), [ONNX Runtime](https://github.com/microsoft/onnxruntime), [piper-phonemize](https://github.com/rhasspy/piper-phonemize) and [eSpeak NG](https://github.com/espeak-ng/espeak-ng).

- [Bryce](https://huggingface.co/csukuangfj/vits-piper-en_US-bryce-medium) uses public domain voice data and a Piper model.
- [Cori](https://huggingface.co/csukuangfj/vits-piper-en_GB-cori-medium) uses voice data by Cori Samuel of LibriVox and a Piper model under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- [LibriTTS-R](https://huggingface.co/csukuangfj/vits-piper-en_US-libritts_r-medium) uses voice data from Google and LibriVox readers and a Piper model under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

The model downloads are unmodified. Raven displays a subset of the available speaker profiles.
