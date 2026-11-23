# sherpa-onnx exposes native methods through JNI: names must survive R8.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# ONNX Runtime / JNI access from native code.
-keep class ai.onnxruntime.** { *; }

# Keep data classes that are serialized into the Room database or read reflectively.
-keep class com.offline.meetingnotes.data.db.** { *; }
-keep class com.offline.meetingnotes.domain.model.** { *; }

-dontwarn org.slf4j.**
-dontwarn org.apache.**
