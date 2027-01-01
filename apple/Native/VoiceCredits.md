# Offline narration

RavenVoice uses the [Phonon library](https://github.com/gradium-ai/xn-ptts/tree/17250de1522f56e047f6ea9517011ab74c2481f8) by Gradium, under the MIT or Apache 2.0 license. Raven selects its CPU code on macOS and adds a function that lets several readers share one loaded model.

The Phonon 31M English model and its voices are from [Gradium](https://huggingface.co/gradium/phonon-31m-en), under the Apache 2.0 license. The download is unmodified. Raven offers ten of the available voices. The voice samples in the app were made with this model.
