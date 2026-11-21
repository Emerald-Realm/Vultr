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
  implementation(libs.mediapipe.tasks.audio) {
    // MediaPipe's graph tasks can send usage statistics to Google through these libraries.
    // Text to speech never uses them, and Raven promises no tracking, so they are left out.
    exclude(group = "com.google.android.datatransport")
  }
  implementation(libs.commons.compress)
  implementation(libs.jna) { artifact { type = "aar" } }
  // Not on Maven Central. scripts/fetch_tts_libraries.sh downloads it and checks its SHA-256.
  implementation(files("libs/sherpa-onnx-1.13.8.aar"))
  implementation(libs.documentFile)

  testImplementation(libs.bundles.testing.jvm)
}
