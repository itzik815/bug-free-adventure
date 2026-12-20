# KosherJava uses no reflection; keep Room-generated code (handled by Room's consumer rules).
-dontwarn org.slf4j.**

# Anthropic SDK: OpenTelemetry (optional tracing, unused here) references AutoValue annotations only at compile time.
-dontwarn com.google.auto.value.**
# Belt and braces on top of the SDK's own rules: the assistant can't be exercised on a device in CI,
# so keep Jackson and Kotlin reflection intact; the SDK's bundled rules keep its own model classes.
-keep class com.fasterxml.jackson.** { *; }
-keep class kotlin.reflect.jvm.internal.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn java.lang.reflect.AnnotatedType
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.beans.**
