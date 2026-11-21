plugins {
  id("voice.library")
  id("voice.compose")
  alias(libs.plugins.metro)
  alias(libs.plugins.kotlin.serialization)
}

dependencies {
  implementation(projects.navigation)
  implementation(projects.core.common)
  implementation(projects.core.ui)
  implementation(projects.core.strings)
  implementation(projects.core.data.api)
  implementation(projects.core.playback)
  implementation(projects.core.scanner)
  implementation(projects.core.documentfile)

  implementation(libs.serialization.json)
  implementation(libs.okhttp)
  implementation(libs.mediapipe.tasks.audio)
  implementation(libs.commons.compress)
  implementation(libs.jna) { artifact { type = "aar" } }
  // Not on Maven Central. scripts/fetch_tts_libraries.sh downloads it and checks its SHA-256.
  implementation(files("libs/sherpa-onnx-2.0.2.aar"))
  implementation(libs.documentFile)

  testImplementation(libs.bundles.testing.jvm)
}
