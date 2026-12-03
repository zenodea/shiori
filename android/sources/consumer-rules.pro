# apksig reads signatures through annotated classes by reflection.
-keep class com.android.apksig.internal.asn1.** { *; }
-keep class com.android.apksig.internal.pkcs1.** { *; }
-keep class com.android.apksig.internal.pkcs7.** { *; }
-keep class com.android.apksig.internal.x509.** { *; }
-keep @com.android.apksig.internal.asn1.Asn1Class class * { *; }
