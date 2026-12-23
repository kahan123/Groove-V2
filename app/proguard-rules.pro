# Groove Music ProGuard / R8 Rules

# NewPipeExtractor & Rhino JavaScript Engine
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.**

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.groove.music.data.remote.dto.**$$serializer { *; }
-keepclassmembers class com.groove.music.data.remote.dto.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.groove.music.social.**$$serializer { *; }
-keepclassmembers class com.groove.music.social.** {
    *** Companion;
}

# Room & Media3
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.media3.**
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.session.** { *; }

# Coroutines & Ktor
-dontwarn io.ktor.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Jump3r pure-Java LAME MP3 encoder
-keep class de.sciss.jump3r.** { *; }
-dontwarn javax.sound.**
-dontwarn java.beans.**
