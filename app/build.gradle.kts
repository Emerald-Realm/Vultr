@file:Suppress("UnstableApiUsage")

import com.android.build.api.dsl.ApkSigningConfig
import com.android.build.api.dsl.ManagedVirtualDevice
import java.util.Properties

plugins {
  id("voice.app")
  id("voice.compose")
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.metro)
}

android {
  ndkVersion = "27.1.12297006"

  namespace = "voice.app"

  androidResources {
    generateLocaleConfig = true
  }

  dependenciesInfo {
    // disable the dependencies info in apks to allow reproducible builds
    // see https://github.com/VoiceAudiobook/Voice/discussions/2862#discussioncomment-13622836
    includeInApk = false
  }

  defaultConfig {
    applicationId = "io.github.emeraldrealm.raven"
    // versionName is user-facing; versionCode must be a unique integer for Play
    versionName = providers.gradleProperty("voice.versionName").orNull ?: "1.9"
    versionCode = providers.gradleProperty("voice.versionCode").orNull?.toInt() ?: 10

    testInstrumentationRunner = "voice.app.VoiceJUnitRunner"
  }

  sourceSets {
    named("androidTest") {
      assets.directories += layout.projectDirectory.dir("../Images").asFile.path
    }
  }

  fun createSigningConfig(name: String): ApkSigningConfig? {
    val rootPropertiesFile = layout.settingsDirectory.file("keystore.properties").asFile
      .takeIf { it.canRead() }
    val propertiesFile = rootPropertiesFile
      ?: layout.settingsDirectory.file("signing/$name/signing.properties").asFile.takeIf { it.canRead() }
      ?: layout.settingsDirectory.file("signing/ci/signing.properties").asFile.takeIf { it.canRead() }
      ?: return null
    return signingConfigs.create(name) {
      val properties = Properties()
      propertiesFile.inputStream().use { input ->
        properties.load(input)
      }
      storeFile = properties["storeFile"]
        ?.toString()
        ?.let(::File)
        ?: File(propertiesFile.parentFile, "signing.keystore")
      storePassword = properties["storePassword"]?.toString() ?: properties["STORE_PASSWORD"] as String
      keyAlias = properties["keyAlias"]?.toString() ?: properties["KEY_ALIAS"] as String
      keyPassword = properties["keyPassword"]?.toString() ?: properties["KEY_PASSWORD"] as String
    }
  }

  val playSigningConfig = createSigningConfig("play")
  val githubSigningConfig = createSigningConfig("github")

  val signingFlavor = "signing"
  flavorDimensions += signingFlavor
  productFlavors {
    register("github") {
      dimension = signingFlavor
      githubSigningConfig?.let { signingConfig = it }
    }
    register("play") {
      dimension = signingFlavor
      playSigningConfig?.let { signingConfig = it }
    }
  }

  buildTypes {
    getByName("release") {
      isMinifyEnabled = true
      isShrinkResources = true
      ndk {
        // AndroidX dependencies retain function symbols, but not full debug information.
        debugSymbolLevel = "SYMBOL_TABLE"
      }
    }
    getByName("debug") {
      // Shrinks the test APK from about 110 MB to a size close to what Play delivers. Code is
      // still debuggable; the mapping file is in build/outputs/mapping.
      isMinifyEnabled = true
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-debug"
      // The voice runtimes ship native code for four CPU types. A test APK for a phone needs
      // only one; Play splits release bundles per CPU type on its own.
      ndk {
        abiFilters += listOf("arm64-v8a")
      }
    }
    // A test build that runs like the store release (optimized, not debuggable), so taps and
    // animations feel the same as for users. It installs beside the store app as "Raven [Test]".
    create("staging") {
      initWith(getByName("release"))
      signingConfig = signingConfigs.getByName("debug")
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-test"
      isDebuggable = false
      matchingFallbacks += listOf("release")
      ndk {
        abiFilters.clear()
        abiFilters += listOf("arm64-v8a")
      }
    }
    all {
      setProguardFiles(
        listOf(
          getDefaultProguardFile("proguard-android-optimize.txt"),
          "proguard.pro",
        ),
      )
      buildConfigField(type = "Boolean", name = "INCLUDE_ANALYTICS", value = "false")
      buildConfigField(type = "String", name = "GOOGLE_BOOKS_API_KEY", value = "\"${googleBooksApiKey()}\"")
    }
  }

  testOptions {
    unitTests {
      isReturnDefaultValues = true
      isIncludeAndroidResources = true
    }
    animationsDisabled = true
    execution = "ANDROIDX_TEST_ORCHESTRATOR"
    managedDevices {
      allDevices.create("voiceDevice", ManagedVirtualDevice::class.java) {
        device = "Pixel 9"
        apiLevel = 33
      }
    }
  }

  lint {
    checkDependencies = true
    ignoreTestSources = true
    checkReleaseBuilds = false
    warningsAsErrors = providers.gradleProperty("voice.warningsAsErrors").get().toBooleanStrict()
  }

  packaging {
    with(resources.pickFirsts) {
      add("META-INF/atomicfu.kotlin_module")
      add("META-INF/core.kotlin_module")
    }
    // Native code that the voice runtimes ship but Raven never loads. MediaPipe's text to speech
    // loads only libmediapipe_tasks_audio_jni; libmediapipe_tasks_jni serves other audio tasks.
    // sherpa-onnx's JNI library needs only ONNX Runtime, not its C and C++ API libraries.
    // JNA ships CPU types that Android phones do not use.
    jniLibs.excludes += listOf(
      "**/libmediapipe_tasks_jni.so",
      "**/libsherpa-onnx-c-api.so",
      "**/libsherpa-onnx-cxx-api.so",
      "lib/mips/**",
      "lib/mips64/**",
      "lib/loongarch64/**",
      "lib/riscv64/**",
      "lib/armeabi/**",
    )
  }

  buildFeatures {
    buildConfig = true
  }

  androidComponents {
    // Debug APKs are copied to a phone by hand, so their file size matters more than install
    // speed: keep native code compressed inside the APK.
    onVariants(selector().withBuildType("debug")) { variant ->
      variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
    onVariants(selector().withBuildType("staging")) { variant ->
      variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
    onVariants(selector().withBuildType("release")) { variant ->
      val hasSigningConfig = variant.productFlavors.any { (_, flavor) ->
        when (flavor) {
          "github" -> githubSigningConfig != null
          "play" -> playSigningConfig != null
          else -> false
        }
      }
      if (!hasSigningConfig) {
        val taskSuffix = variant.name.replaceFirstChar { it.uppercase() }
        tasks.configureEach {
          if (name == "package$taskSuffix" || name == "bundle$taskSuffix") {
            doFirst {
              throw GradleException(
                "Release builds require signing. Create an ignored keystore.properties file at the repo root.",
              )
            }
          }
        }
      }
    }
  }
}

dependencies {
  implementation(projects.core.strings)
  implementation(projects.core.ui)
  implementation(projects.core.common)
  implementation(projects.core.data.api)
  implementation(projects.core.data.impl)
  implementation(projects.core.playback)
  implementation(projects.core.scanner)
  implementation(projects.core.featureflag)
  implementation(projects.core.initializer)
  implementation(projects.features.playbackScreen)
  implementation(projects.navigation)
  implementation(projects.core.sleeptimer.api)
  implementation(projects.core.sleeptimer.impl)
  implementation(projects.features.sleepTimer)
  implementation(projects.features.settings)
  implementation(projects.features.folderPicker)
  implementation(projects.features.bookOverview)
  implementation(projects.features.ebook)
  implementation(projects.core.search)
  implementation(projects.features.cover)
  implementation(projects.core.documentfile)
  implementation(projects.features.onboarding)
  implementation(projects.features.widget)

  implementation(libs.appCompat)
  implementation(libs.datastore)

  implementation(libs.navigation3.ui)

  implementation(libs.serialization.json)

  // Play-flavored builds ship the monthly rating reminder; sideloaded builds ship a no-op.
  "playImplementation"(projects.features.review.play)
  "githubImplementation"(projects.features.review.noop)

  implementation(projects.core.remoteconfig.api)
  implementation(projects.core.remoteconfig.noop)

  implementation(projects.core.analytics.api)
  implementation(projects.core.analytics.noop)

  debugImplementation(projects.core.logging.debug)

  implementation(libs.androidxCore)

  testImplementation(libs.junit)
  testImplementation(libs.mockk)

  testImplementation(libs.androidX.test.runner)
  testImplementation(libs.androidX.test.junit)
  testImplementation(libs.androidX.test.core)
  testImplementation(libs.robolectric)
  testImplementation(libs.coroutines.test)
  testImplementation(kotlin("reflect"))

  debugImplementation(libs.compose.ui.testManifest)

  androidTestImplementation(platform(libs.compose.bom))
  androidTestImplementation(libs.androidX.test.espresso.core)
  androidTestImplementation(libs.androidX.test.runner)
  androidTestImplementation(libs.androidX.test.rules)
  androidTestImplementation(libs.androidX.test.junit)
  androidTestImplementation(libs.media3.testUtils.core)
  androidTestImplementation(libs.koTest.assert)
  androidTestImplementation(libs.androidX.test.services)
  androidTestImplementation(libs.androidX.test.uiautomator)
  androidTestImplementation(libs.compose.ui.testJunit)
  androidTestImplementation(libs.coroutines.test)
  androidTestUtil(libs.androidX.test.orchestrator)
}

// Read from ignored local.properties (googleBooksApiKey=...), a Gradle property, or the environment; never committed.
fun googleBooksApiKey(): String {
  val localFile = layout.settingsDirectory.file("local.properties").asFile
  val local = Properties().apply { if (localFile.exists()) localFile.inputStream().use(::load) }
  return (
    providers.gradleProperty("raven.googleBooksApiKey").orNull
      ?: local.getProperty("googleBooksApiKey")
      ?: providers.environmentVariable("GOOGLE_BOOKS_API_KEY").orNull
      ?: ""
    ).trim().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
}
