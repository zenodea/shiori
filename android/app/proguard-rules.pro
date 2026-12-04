# Keep rules of the app itself. The extension ABI's rules live in :android:sourceapi (consumer rules).

# The outer screen: the phone's own window library calls these back by name.
-keep class androidx.window.area.** { *; }
-keep class androidx.window.extensions.core.** { *; }
-keep class androidx.window.reflection.** { *; }
