# JavaScript bridge methods invoked by WebView
-keepclassmembers class com.tvcaster.app.detect.JsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Google Cast SDK reflection-instantiated OptionsProvider
-keep class com.tvcaster.app.cast.CastOptionsProvider { *; }
-keep class com.google.android.gms.cast.framework.** { *; }
-dontwarn com.google.android.gms.cast.**

# kotlinx-serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.tvcaster.app.**$$serializer { *; }
-keepclassmembers class com.tvcaster.app.** {
    *** Companion;
}

# Room & Ktor CIO / kotlinx-io
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn io.ktor.**
-dontwarn kotlinx.io.**
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
