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

# Protobuf lite (used by MediaPipe) finds message fields by name at runtime. Without this R8
# removes or renames them, and Kokoro fails with "Field useStreamMode_ ... not found".
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-keep class com.google.mediapipe.tasks.** { *; }
# JNA reads Structure fields and their @FieldOrder annotation by reflection, and calls callbacks
# by their interface method. R8 must keep all three for Phonon's result struct and frame callback.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * extends com.sun.jna.Structure { public *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class voice.features.ebook.voices.PhononTTS { *; }
