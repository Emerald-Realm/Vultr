# JEBML uses reflection
-keepclassmembers class * extends org.ebml.Element {
    <init>(...);
}

# Phonon is called through JNA, and sherpa-onnx (Piper voices) through JNI. Both look up
# classes and members by name from native code.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class voice.features.ebook.voices.PhononTTS$** { *; }
-dontwarn java.awt.**
-keep class com.k2fsa.sherpa.onnx.** { *; }

# MediaPipe's remote usage logging is excluded on purpose (see features/ebook/build.gradle.kts).
# Only MediaPipe's graph task runner refers to it, and text to speech does not use that runner.
-dontwarn com.google.android.datatransport.**
# AutoValue annotations are compile-time only; MediaPipe's classes keep references to them.
-dontwarn com.google.auto.value.AutoValue
-dontwarn com.google.auto.value.AutoValue$Builder
