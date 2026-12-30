# Keep OpenReadEra JNI native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Room entities and DAOs
-keep class androidx.room.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# PDFBox loads fonts, filters and security handlers by reflection
-keep class com.tom_roush.** { *; }
# Optional JPEG 2000 decoder that this app does not ship
-dontwarn com.gemalto.jp2.**

# ONNX Runtime uses JNI lookups by class and method name.
-keep class ai.onnxruntime.** { *; }
