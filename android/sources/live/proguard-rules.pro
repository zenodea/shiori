# Only what the tests call by name. Everything behind it has to survive on the two modules' own consumer rules.
-keep class shiori.android.sources.live.LiveFlow { public *; }
-keep class shiori.sourceapi.SourceApi { public *; }
-keep class shiori.sourceapi.ChallengeActivity { public *; }
-keep class shiori.sourceapi.ChallengeActivity$Companion { public *; }
# The test runner comes in the test APK but shares this class with the app.
-keep class androidx.tracing.** { *; }
