# JNA's native dispatch and reflection require stable class/member names.
-keep class com.sun.jna.** { *; }
-keepattributes RuntimeVisibleAnnotations
-dontwarn java.awt.**
# Keep exported function names, public structure fields and no-arg constructors.
-keep class com.lumina.tv.player.erika.ErikaNative$** { *; }
-keep interface com.lumina.tv.player.erika.ErikaNative$** { *; }
