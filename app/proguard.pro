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
