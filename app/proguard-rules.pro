# ProGuard / R8 rules for DocScanner (Compose + ML Kit + CameraX + Coil)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# CameraX uses reflection for Camera2Config provider
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }

# ML Kit Document Scanner
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.common.annotation.KeepName { *; }
-dontwarn com.google.mlkit.**

# Coil
-dontwarn okhttp3.**
-dontwarn okio.**
