# Preserve stack trace line numbers with anonymized source file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep @Keep annotated classes and members
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# --- WebRTC (JNI callbacks & native wrappers) ---
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# --- Room Database & DAOs ---
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class *_*Impl { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.* *;
}
-dontwarn androidx.room.**

# --- Firebase, Play Services & Credential Manager ---
-keep class com.google.firebase.** { *; }
-keepclassmembers class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.libraries.identity.** { *; }
-keep class androidx.credentials.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.credentials.**

# --- Moshi / Retrofit / OkHttp ---
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers class * {
    @com.squareup.moshi.FromJson *;
    @com.squareup.moshi.ToJson *;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.squareup.moshi.** { *; }
-keep class kotlin.Metadata { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# --- Kotlin Coroutines ---
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# --- App data models, Room entities, and BuildConfig reflection ---
-keep class com.example.BuildConfig { *; }
-keep class com.example.data.** { *; }
-keep class com.example.online.data.** { *; }
-keep class com.example.sms.** { *; }
-keep class com.example.online.webrtc.IceServerConfig { *; }
-keep class com.example.online.webrtc.IcePayload { *; }
-keep class com.example.online.webrtc.CallSignalOffer { *; }
-keep class com.example.online.webrtc.ManualSignalPacket { *; }
