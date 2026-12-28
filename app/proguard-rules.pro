# Preserve WebView JavaScript bridge entry points if minification is enabled later.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.jwxt.express.webview.AutoLoginJsBridge { *; }
