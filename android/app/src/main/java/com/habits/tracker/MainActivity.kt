package com.habits.tracker

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/**
 * يعرض ملف index.html المضمَّن داخل التطبيق على عنوان https://app.local
 * حتى تعمل التخزين المحلي (localStorage) والمزامنة بشكل سليم.
 */
class MainActivity : Activity() {

    private val host = "app.local"
    private val bg = Color.parseColor("#05050A")
    private val reqFile = 11
    private val reqSave = 12

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingText = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg

        web = WebView(this)
        web.setBackgroundColor(bg)
        setContentView(web)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.textZoom = 100
        s.setSupportZoom(false)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        web.addJavascriptInterface(Bridge(), "AndroidBridge")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                serve(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == host) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (e: Exception) { }
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: WebChromeClient.FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    startActivityForResult(params!!.createIntent(), reqFile)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    callback?.onReceiveValue(null)
                    false
                }
            }
        }

        if (savedInstanceState == null) web.loadUrl("https://$host/index.html")
        else web.restoreState(savedInstanceState)
    }

    // ---- تقديم ملفات التطبيق من مجلد assets
    private fun serve(u: Uri): WebResourceResponse? {
        if (u.host != host) return null
        var path = (u.path ?: "/").trimStart('/')
        if (path.isEmpty()) path = "index.html"
        if (path.contains("..")) return notFound()
        return try {
            WebResourceResponse(mime(path), "UTF-8", assets.open(path))
        } catch (e: Exception) {
            notFound()
        }
    }

    private fun notFound() = WebResourceResponse(
        "text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun mime(p: String): String = when (p.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html"
        "js" -> "application/javascript"
        "json", "webmanifest" -> "application/json"
        "css" -> "text/css"
        "png" -> "image/png"
        "svg" -> "image/svg+xml"
        else -> "application/octet-stream"
    }

    // ---- جسر لحفظ النسخة الاحتياطية (التنزيل عبر blob لا يعمل داخل WebView)
    inner class Bridge {
        @JavascriptInterface
        fun saveFile(name: String, text: String) {
            runOnUiThread {
                pendingText = text
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "application/json"
                i.putExtra(Intent.EXTRA_TITLE, name)
                try {
                    startActivityForResult(i, reqSave)
                } catch (e: Exception) {
                    web.evaluateJavascript("window.__nativeSaved&&window.__nativeSaved(false)", null)
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == reqFile) {
            val r: Array<Uri>? =
                if (resultCode == RESULT_OK && data != null)
                    WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                else null
            fileCallback?.onReceiveValue(r)
            fileCallback = null
            return
        }
        if (requestCode == reqSave) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                var ok = false
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(pendingText.toByteArray(Charsets.UTF_8))
                    }
                    ok = true
                } catch (e: Exception) { }
                web.evaluateJavascript("window.__nativeSaved&&window.__nativeSaved($ok)", null)
            }
            pendingText = ""
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() { super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
