# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in the Android SDK's default ProGuard configuration.

# 保留注解与泛型签名（Room / Compose / Kotlin 协程反射所需）
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations

# Room 实体与 DAO 通过反射构造，保留全成员
-keep class com.openreader.app.data.db.** { *; }
-keep class androidx.room.** { *; }

# 第三方库自带 consumer rules，这里仅消除已知告警
-dontwarn androidx.compose.**
-dontwarn com.google.mlkit.**
-dontwarn androidx.camera.**
-dontwarn kotlinx.coroutines.**
