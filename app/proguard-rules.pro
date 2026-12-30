# Phase 9 release rules. AndroidX/Room/Compose ship consumer rules that
# cover their generated/reflection code; LETSDIVE itself uses no reflection,
# no serialization-by-name and no JNI, so no broad keeps are needed.
# Keep generic signatures + annotations for Room/Compose runtime metadata.
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
# Enum valueOf/values are used for persisted state names.
-keepclassmembers enum app.letsdive.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# Accessibility service + receivers are referenced from the manifest
# (aapt keeps them); keep class names for honest crash reports.
-keepnames class app.letsdive.accessibility.LetsdiveAccessibilityService
-keepnames class app.letsdive.agent.BootReceiver
-keepnames class app.letsdive.agent.WatchdogReceiver
