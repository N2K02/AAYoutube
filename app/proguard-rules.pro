# Keep line numbers so crash stack traces stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Methods the YouTube page calls through the WebView script bridge must keep their names.
-keep class com.aayoutube.app.WebBridge { *; }
-keepclassmembers class com.aayoutube.app.WebBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.aayoutube.app.BrowseBridge { *; }
-keepclassmembers class com.aayoutube.app.BrowseBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Stable Rust JNI entry point even if a future build uses R8.
-keep class com.aayoutube.app.NativeTimedTextBridge { *; }
