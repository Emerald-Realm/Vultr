plugins {
  id("voice.library")
  id("voice.compose")
  alias(libs.plugins.metro)
  alias(libs.plugins.kotlin.serialization)
}

dependencies {
  implementation(projects.navigation)
  implementation(projects.core.common)
  implementation(projects.core.initializer)
  implementation(projects.core.ui)
  implementation(projects.core.strings)
  implementation(projects.core.data.api)
  implementation(projects.core.playback)
  implementation(projects.core.scanner)
  implementation(projects.core.documentfile)

  implementation(libs.serialization.json)
  implementation(libs.okhttp)
  implementation(libs.jna) { artifact { type = "aar" } }
  implementation(libs.documentFile)
  // Live captions read the audio file with the same file readers as the player.
  implementation(libs.media3.exoplayer)
  implementation(libs.media3.inspector)

  testImplementation(libs.bundles.testing.jvm)
}
