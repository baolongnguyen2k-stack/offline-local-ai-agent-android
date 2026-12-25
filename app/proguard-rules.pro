# Giữ lại các lớp JNI của MediaPipe GenAI khi minify bản release
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**
