# PlayTube Release ProGuard Rules

# 1. NewPipe Extractor (Critical: uses reflection and Rhino JS engine)
-keep class org.schabi.newpipe.extractor.** { *; }
-keep interface org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**

# 2. Hilt / Dagger
-keep class dagger.hilt.android.internal.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$ComponentManager { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class *

# 3. Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# 4. Media3 / ExoPlayer, Coil, OkHttp (rely on official embedded consumer ProGuard rules for optimal R8 shrinking)
-dontwarn androidx.media3.**
-dontwarn coil3.**
-dontwarn okhttp3.**

# 5. Kotlin Serialization
-keepattributes Signature, EnclosingMethod, InnerClasses, RuntimeVisibleAnnotations, AnnotationDefault
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keep,includedescriptorclasses class com.arslandaim.playtube.**$$serializer { *; }
-keepclassmembers class com.arslandaim.playtube.** {
    *** Companion;
}
-keepclasseswithmembers class com.arslandaim.playtube.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 6. JSOUP (Used by NewPipe Extractor)
-keep class org.jsoup.** { *; }

# 7. PlayTube Navigation
-keep class com.arslandaim.playtube.ui.navigation.** { *; }
-keepclassmembers class com.arslandaim.playtube.ui.navigation.** { *; }

# 8. Missing JDK/desktop classes referenced optionally by transitive libraries
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.script.ScriptEngineFactory
