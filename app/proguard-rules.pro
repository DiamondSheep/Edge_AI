# GenieX loads its runtimes and native plugins by name. Keep SDK wrappers and JNI entry points.
-keep class com.geniex.sdk.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
# Android instantiates these components by their manifest names.
-keep class com.modelforphone.qwen35.MainActivity { *; }
-keep class com.modelforphone.qwen35.InfoActivity { *; }
-keep class com.modelforphone.qwen35.CaptureFileProvider { *; }
# GenieX native JNI calls FindClass("kotlin/Pair") when extracting VLM media paths.
-keep class kotlin.Pair { *; }
# sherpa-onnx JNI binds to these Kotlin classes and native methods by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
