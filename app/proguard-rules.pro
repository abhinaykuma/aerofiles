# AeroFiles (BouncyFileManager) ProGuard / R8 Rules

# Preserve readable stack traces for crash diagnostics (AeroFilesApplication crash recorder)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# =====================================================================
# Kotlin Coroutines & Kotlin Serialization
# =====================================================================
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.expressive.files.**$$serializer { *; }
-keepclassmembers class com.expressive.files.** {
    *** Companion;
}
-keepclasseswithmembers class com.expressive.files.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**
-dontwarn kotlinx.coroutines.**

# =====================================================================
# PDFBox-Android & BouncyCastle (Password Protection / Encryption)
# =====================================================================
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**

# SecurityProvider loads BouncyCastleProvider reflectively via Class.forName
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# =====================================================================
# Apache POI / XMLBeans / Aalto / StAX
# =====================================================================
-keep class org.apache.poi.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class org.openxmlformats.schemas.** { *; }
-keep class com.microsoft.schemas.** { *; }
-keep class org.etsi.uri.** { *; }
-keep class org.w3.x2000.** { *; }
-keep class com.fasterxml.aalto.** { *; }
-keep class org.codehaus.stax2.** { *; }
-keep class javax.xml.stream.** { *; }

-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.openxmlformats.schemas.**
-dontwarn com.microsoft.schemas.**
-dontwarn org.etsi.uri.**
-dontwarn org.w3.x2000.**
-dontwarn com.fasterxml.aalto.**
-dontwarn org.codehaus.stax2.**
-dontwarn javax.xml.stream.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.commons.**
-dontwarn org.apache.xml.security.**
-dontwarn org.apache.batik.**
-dontwarn de.rototor.pdfbox.**
-dontwarn com.graphbuilder.**
-dontwarn org.w3c.dom.**
-dontwarn javax.xml.**
-dontwarn java.lang.management.**

# =====================================================================
# Coil 3 Image Loading & Video Frame Decoders
# =====================================================================
-keep class coil3.** { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-dontwarn coil3.**

# =====================================================================
# NanoHTTPD (Wi-Fi PC Transfer Server)
# =====================================================================
-keep class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# =====================================================================
# SMBJ (SMB2/3 Client) & SLF4J
# =====================================================================
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn org.slf4j.**
-dontwarn javax.security.auth.**
-dontwarn org.ietf.jgss.**

# =====================================================================
# Sardine-Android (WebDAV Client) & SimpleXML
# =====================================================================
-keep class com.thegrizzlylabs.sardineandroid.** { *; }
-keep class org.simpleframework.xml.** { *; }
-keepattributes ElementList,Root,Attribute,Element,Text
-dontwarn com.thegrizzlylabs.sardineandroid.**
-dontwarn org.simpleframework.xml.**
-dontwarn okhttp3.**
-dontwarn okio.**

# =====================================================================
# Shizuku AIDL & UserService
# =====================================================================
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class com.expressive.files.shizuku.** { *; }
-keep class * implements android.os.IInterface { *; }
-keepclassmembers class * extends android.os.Binder {
    public static *** asInterface(android.os.IBinder);
}
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# =====================================================================
# ML Kit Document Scanner & Text Recognition (full flavor; harmlessly ignored in foss)
# =====================================================================
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-keep class com.google.android.gms.common.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.firebase.**

# =====================================================================
# AndroidX Media3 (ExoPlayer & MediaSessionService)
# =====================================================================
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# =====================================================================
# AndroidX WorkManager (DownloadJanitorWorker & Constraints)
# =====================================================================
-keep class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**

# =====================================================================
# App Services & Encrypted Preferences / Biometrics
# =====================================================================
-keep class com.expressive.files.service.** { *; }
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
