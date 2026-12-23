# Debug build R8 rules.
#
# The default debug APK enables R8 code shrinking (isMinifyEnabled = true)
# but keeps readable names for debugging and disables resource shrinking.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# JNI entry points are bound by exact Java_<package>_<class>_<method> symbols
# in llama_jni.cpp, image_jni.cpp and omni_jni.cpp.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Calls from native code via GetMethodID.
-keepclassmembers class com.mobiinfer.demo.LlamaEngine {
    private void onPrefillProgressFromNative(int, int, int, long);
}
-keep class com.mobiinfer.demo.ImageEngine$Bridge { *; }