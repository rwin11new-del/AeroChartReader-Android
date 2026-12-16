# Keep JS bridge methods
-keepclassmembers class com.rwin.aerochartreader.** {
    @android.webkit.JavascriptInterface <methods>;
}