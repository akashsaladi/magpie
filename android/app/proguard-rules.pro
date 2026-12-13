# youtubedl-android loads its classes and Jackson mappers by reflection
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
# it unzips python/ffmpeg with commons-compress, which creates zip extra-field classes by reflection
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn java.beans.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
