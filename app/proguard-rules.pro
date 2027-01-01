# MoYue Reader R8 / ProGuard Rules

# 1. OpenCC4J + houbb heaven reflective instantiation via Instances.singleton(Class)
-keep class com.github.houbb.opencc4j.support.** { *; }
-keep class com.github.houbb.opencc4j.core.** { *; }
-keep class com.github.houbb.heaven.support.instance.** { *; }
-keep class com.github.houbb.nlp.common.segment.** { *; }
-keep class com.github.houbb.nlp.common.dfa.** { *; }

# Optional Jieba segmenter referenced by unused HuaBanSegment in opencc4j
-dontwarn com.huaban.analysis.jieba.**
-dontwarn com.github.houbb.heaven.**

# 2. Apache Commons Compress optional codecs & Java desktop/NIO extras not present on Android
-dontwarn org.apache.commons.compress.**
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.apache.commons.io.**
-dontwarn java.nio.file.**
-dontwarn javax.naming.**

# 3. JunRAR optional SLF4J / logging bindings
-dontwarn com.github.junrar.**
-dontwarn org.slf4j.**
-dontwarn org.apache.logging.**

# 4. Coil / OkHttp optional platform integrations (app is 100% offline)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# 5. Keep line numbers for readable crash stack traces
-keepattributes SourceFile,LineNumberTable
