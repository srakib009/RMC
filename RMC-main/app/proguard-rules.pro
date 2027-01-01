# RM Caller ProGuard / R8 keep rules

# Preserve line numbers for readable stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Android Manifest entry points
-keep class com.example.MainActivity { *; }
-keep class com.example.VoxSipApplication { *; }
-keep class com.example.service.SipCallService { *; }

# Keep SIP engine, RTP audio, codecs, and models intact
-keep class com.example.sip.** { *; }

# Keep Room entities, DAOs, Database, DataStore settings, and AmarIP balance sync
-keep class com.example.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Preserve enums used in SIP models, settings, and Room converters
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Android WebView, CookieManager, and JS interface bindings for AmarIP portal
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class android.webkit.CookieManager { *; }
-keep class android.webkit.WebView** { *; }

# Preserve Android Audio routing & hardware effects classes
-keep class android.media.AudioDeviceInfo { *; }
-keep class android.media.AudioDeviceCallback { *; }
-keep class android.media.audiofx.** { *; }

# Kotlin Coroutines & Flow
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.flow.**
