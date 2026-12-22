import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
  id("voice.kmp.library")
}

// The Apple app consumes shared business logic through this one framework.
// Swift talks to RavenCore; the modules behind it stay internal to Kotlin.
kotlin {
  targets.withType<KotlinNativeTarget>().configureEach {
    binaries.framework {
      baseName = "RavenShared"
      isStatic = true
    }
  }
  // The platform runtimes share the same model checksums, speaker IDs and voice descriptions.
  sourceSets.getByName("commonMain").kotlin.srcDir(
    "../features/ebook/src/main/kotlin/voice/features/ebook/voices/catalog",
  )
  sourceSets.getByName("commonMain").dependencies {
    implementation(projects.core.common)
    implementation(projects.core.data.api)
  }
}
