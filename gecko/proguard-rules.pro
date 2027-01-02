-keep class com.aayoutube.app.NativeTimedTextBridge { *; }
-keep class org.mozilla.gecko.** { *; }
-keep class org.mozilla.geckoview.** { *; }

# Readable crash stacks
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# MediaButtonReceiver for Bluetooth/wired media button routing
-keep class androidx.media.session.MediaButtonReceiver { *; }
