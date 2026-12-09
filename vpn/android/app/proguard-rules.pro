# wireguard-go calls back into these classes from native code.
-keep class com.wireguard.android.backend.** { *; }
-keep class com.wireguard.config.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
# Optional references the app never uses.
-dontwarn javax.annotation.**
-dontwarn androidx.fragment.app.**
