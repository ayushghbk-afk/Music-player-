# Native media playback and DSP are invoked through Android/Media3 APIs.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class com.aether.audio.player.playback.AetherDspProcessor { *; }
-keep class com.aether.audio.player.playback.StudioRack { *; }
-keep class com.aether.audio.player.playback.PlaybackManager { *; }
-keep class com.aether.audio.player.playback.MusicPlayerService { *; }

# Gson persists the native library and Studio models through reflection.
-keepclassmembers class com.aether.audio.player.model.** { <fields>; }
-keepclassmembers class com.aether.audio.player.player.StudioSettings { <fields>; }
-keepclassmembers class com.aether.audio.player.player.StudioRackSettings { <fields>; }
-keepclassmembers class com.aether.audio.player.player.ParametricBand { <fields>; }

# Parcelable creators are looked up by Android.
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

-dontwarn kotlinx.coroutines.**
