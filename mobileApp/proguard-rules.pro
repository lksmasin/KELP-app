# KELP Android Mobile & Tablet — R8 / ProGuard release rules

# Preserve readable crash stack traces & annotations
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class page.kelp.**$$serializer { *; }
-keepclassmembers class page.kelp.** {
    *** Companion;
}
-keepclasseswithmembers class page.kelp.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Ktor / OkHttp / Coroutines / SLF4J optional bindings
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn java.lang.instrument.**
-dontwarn java.lang.management.**
-dontwarn sun.misc.Unsafe

# SQLDelight
-keep class app.cash.sqldelight.** { *; }

# Media3 / ExoPlayer & MediaSession
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# CameraX & ZXing open-source QR scanner
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**
-keep class com.google.zxing.** { *; }
