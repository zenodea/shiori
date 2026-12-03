# Extensions are compiled against these names and looked up at run time, so nothing here may be renamed, removed or
# made less visible. Based on Mihon's rules (Apache-2.0); see NOTICE.md.

-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,Exceptions

# The extension ABI itself: extended, implemented, constructed and called by extensions. Private members too: current
# Keiyoushi extensions set HttpSource's private `headers$delegate` field by reflection.
-keep class eu.kanade.tachiyomi.** { *; }

# Injekt reads the injected type from the generic superclass of its type tokens.
-keep,allowshrinking class * extends uy.kohesive.injekt.api.FullTypeReference

# Libraries extensions expect the app to contain.
-keep class androidx.preference.** { public protected *; }
-keep class app.cash.quickjs.** { *; }
-keep class com.squareup.zstd.** { *; }
-keep class kotlin.** { public protected *; }
-keep class kotlinx.coroutines.** { public protected *; }
-keep class kotlinx.serialization.** { public protected *; }
-keep class okhttp3.** { public protected *; }
-keep class okio.** { public protected *; }
-keep class org.jsoup.** { public protected *; }
-keep class rx.** { public protected *; }
-keep class uy.kohesive.injekt.** { public protected *; }

# RxJava 1 finds these fields by name.
-keepclassmembers class rx.internal.util.unsafe.*ArrayQueue*Field* { long producerIndex; long consumerIndex; }
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueProducerNodeRef { rx.internal.util.atomic.LinkedQueueNode producerNode; }
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueConsumerNodeRef { rx.internal.util.atomic.LinkedQueueNode consumerNode; }

-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-keepclassmembers class * implements java.io.Serializable { java.lang.Object writeReplace(); java.lang.Object readResolve(); }

-dontwarn sun.misc.**
-dontwarn org.slf4j.**
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
