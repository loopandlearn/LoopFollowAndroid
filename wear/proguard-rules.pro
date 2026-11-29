# The phone and the watch exchange these as JSON; their serializers are looked up by name.
-keep,includedescriptorclasses class com.loopandlearn.loopfollow.watch.**$$serializer { *; }
-keepclassmembers class com.loopandlearn.loopfollow.watch.** { *** Companion; }
-keepclasseswithmembers class com.loopandlearn.loopfollow.watch.** { kotlinx.serialization.KSerializer serializer(...); }
