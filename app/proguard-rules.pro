# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room entities, DAOs, and database subclasses
-keep class com.example.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Android exported / manifest-referenced components
-keep class com.example.MainActivity { *; }
-keep class com.example.blocker.** { *; }
-keep class com.example.data.PomodoroCompletionReceiver { *; }
-keep class com.example.data.BootAndTimeSyncReceiver { *; }

# Keep Compose UI state data classes used across threads/reflection
-keep class com.example.ui.*UiState { *; }
-keep class com.example.ui.PomodoroUiState { *; }

# Persisted enum values resolved via valueOf()
-keepclassmembers enum com.example.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.example.blocker.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Prevent R8 warnings from optional JDK / AndroidX references
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
