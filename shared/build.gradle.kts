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
  sourceSets.getByName("commonMain").dependencies {
    implementation(projects.core.common)
    implementation(projects.core.data.api)
  }
}
