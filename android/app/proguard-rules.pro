# Proguard / R8 rules for Acquiring

# Keep kotlinx.serialization models and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.acquiring.android.**$$serializer { *; }
-keepclassmembers class com.acquiring.android.** {
    *** Companion;
}
-keepclasseswithmembers class com.acquiring.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room projection data classes & enums referenced by name
-keep class com.acquiring.android.SongBrowseRow { *; }
-keep class com.acquiring.android.SongBrowseGroupCount { *; }
-keep class com.acquiring.android.SongBrowseMetadataStatus { *; }
-keepclassmembers enum com.acquiring.android.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep OkHttp / Jsoup optional platform references quiet
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
