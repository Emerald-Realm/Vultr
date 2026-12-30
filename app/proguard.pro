# JEBML uses reflection
-keepclassmembers class * extends org.ebml.Element {
    <init>(...);
}

# Phonon is called through JNA, which looks up classes and members by name from native code.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class voice.features.ebook.voices.PhononTTS$** { *; }
-keep class voice.features.ebook.captions.TinyAsrEngine$** { *; }
-dontwarn java.awt.**

# JNA reads Structure fields and their @FieldOrder annotation by reflection, and calls callbacks
# by their interface method. R8 must keep all three for Phonon's result struct and frame callback.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * extends com.sun.jna.Structure { public *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class voice.features.ebook.voices.PhononTTS { *; }

# sherpa-onnx (Piper voices) reads its config fields and builds GeneratedAudio from native code,
# by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
