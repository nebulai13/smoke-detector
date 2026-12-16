# R8 rules of the release build. The libraries ship their own consumer rules (kotlinx.serialization, Room, OkHttp,
# coroutines); what is here is what this app adds, kept small on purpose.

# kotlinx.serialization: the generated serializers of the app's own @Serializable classes (:core, :screens) are found
# through their companion's serializer() and the $$serializer class; keep both (the rules the library documents).
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
# The names of serializable enums and their @SerialName are read reflectively by the generated code.
-keepclassmembers @kotlinx.serialization.Serializable enum org.smokedetector.** { *; }

# Room: the generated database implementation is created by name (Room.databaseBuilder).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# OkHttp: optional platform integrations it probes for and does not need on Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**
