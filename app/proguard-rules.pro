# Forma's own code needs no keep rules: it uses no reflection. kotlinx.serialization, Room,
# Coil, Health Connect and the Anthropic SDK (Jackson) all ship their own consumer rules.

# Keep readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# A compile-time-only annotation that OpenTelemetry (a dependency of the Anthropic SDK) refers to.
# It is not on the runtime classpath and is never loaded.
-dontwarn com.google.auto.value.AutoValue

# ML Kit (on-device Gemini Nano) finds its component registrars by name in the manifest and creates
# them by reflection. The rule shipped with firebase-components 16.1.0 keeps the classes but not
# their constructors, which R8 then removes, and ML Kit fails to start in release builds only.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
