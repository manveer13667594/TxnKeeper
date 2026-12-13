# ---- ML Kit text recognition (fixes release crash in TextRecognition.getClient) ----
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.vision.** { *; }

# ML Kit discovers components via ComponentRegistrar implementations
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class * implements com.google.mlkit.common.sdkinternal.** { *; }
-keep class com.google.mlkit.common.internal.MlKitComponentDiscoveryService { *; }
-keep class com.google.mlkit.common.sdkinternal.MlKitInitProvider { *; }

-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_**

# ---- Native (JNI) code, e.g. whisperkit: method names must not be renamed ----
-keepclasseswithmembernames class * {
    native <methods>;
}

# ---- Rive animations (JNI + reflection) ----
-keep class app.rive.** { *; }
-dontwarn app.rive.**

# Keep line numbers so release stack traces stay readable
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# ---- Home screen widgets (Glance draws them through WorkManager) ----
# WorkManager creates these by reflection. Without the constructor, widgets stay on the loading circle.
-keep class * extends androidx.work.InputMerger { <init>(); }

# ---- On-device reading model (Rust + ONNX through UniFFI and JNA) ----
# JNA finds its native glue and the bindings' callback/struct classes by reflection and name.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# ---- ONNX Runtime (PaddleOCR comparison) ----
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
