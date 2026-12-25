package com.chikor.browser

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var tabsBar: LinearLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var urlInput: EditText

    private val tabs = mutableListOf<WebView>()
    private var activeIndex = 0
    private var pendingPermissionRequest: PermissionRequest? = null

    private val prefs by lazy { getSharedPreferences("chikor_session", MODE_PRIVATE) }

    private val blockedDomains = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "ads.youtube.com", "pagead2.googlesyndication.com",
        "adnxs.com", "popads.net", "popcash.net", "propellerads.com",
        "taboola.com", "outbrain.com", "moatads.com", "rubiconproject.com"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabsBar = findViewById(R.id.tabsBar)
        webContainer = findViewById(R.id.webContainer)
        urlInput = findViewById(R.id.urlInput)

        CookieManager.getInstance().setAcceptCookie(true)
        ensureMediaPermissions()

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            currentWebView()?.let { if (it.canGoBack()) it.goBack() }
        }
        findViewById<ImageButton>(R.id.btnReload).setOnClickListener {
            currentWebView()?.reload()
        }
        findViewById<Button>(R.id.btnNewTab).setOnClickListener {
            addTab("https://www.google.com", switchTo = true)
        }

        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                loadUrlOrSearch(urlInput.text.toString())
                true
            } else false
        }

        restoreSession()
    }

    private fun ensureMediaPermissions() {
        val needed = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            pendingPermissionRequest?.let { req ->
                req.grant(req.resources)
                pendingPermissionRequest = null
            }
        }
    }

    private fun restoreSession() {
        val raw = prefs.getString("tab_urls", null)
        val savedIndex = prefs.getInt("active_index", 0)
        val urls = mutableListOf<String>()

        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i)
                    if (u.isNotBlank()) urls.add(u)
                }
            } catch (_: Exception) { }
        }

        if (urls.isEmpty()) {
            urls.add("https://www.google.com")
        }

        urls.forEachIndexed { idx, url ->
            addTab(url, switchTo = (idx == savedIndex.coerceIn(0, urls.lastIndex)))
        }
    }

    private fun saveSession() {
        val arr = JSONArray()
        tabs.forEach { wv -> arr.put(wv.url ?: "https://www.google.com") }
        prefs.edit()
            .putString("tab_urls", arr.toString())
            .putInt("active_index", activeIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)))
            .apply()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun addTab(url: String, switchTo: Boolean) {
        val webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val host = request?.url?.host?.lowercase() ?: return null
                    if (blockedDomains.any { host.contains(it) }) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (view == currentWebView() && url != null) {
                        urlInput.setText(url)
                    }
                    saveSession()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    if (request == null) return
                    val camOk = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    val micOk = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (camOk && micOk) {
                        request.grant(request.resources)
                    } else {
                        pendingPermissionRequest = request
                        ensureMediaPermissions()
                    }
                }
            }

            loadUrl(url)
        }

        tabs.add(webView)
        webContainer.addView(webView)
        if (switchTo) {
            switchToTab(tabs.lastIndex)
        } else {
            webView.visibility = WebView.GONE
            refreshTabsBar()
        }
        saveSession()
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        activeIndex = index
        tabs.forEachIndexed { i, wv ->
            wv.visibility = if (i == index) WebView.VISIBLE else WebView.GONE
        }
        urlInput.setText(tabs[index].url ?: "")
        refreshTabsBar()
        saveSession()
    }

    private fun closeTab(index: Int) {
        if (tabs.size <= 1) return
        val wv = tabs.removeAt(index)
        webContainer.removeView(wv)
        wv.destroy()
        val nextIndex = index.coerceAtMost(tabs.lastIndex)
        switchToTab(nextIndex)
    }

    private fun refreshTabsBar() {
        tabsBar.removeAllViews()
        tabs.forEachIndexed { idx, wv ->
            val chip = Button(this).apply {
                val title = wv.title?.take(14)?.ifBlank { "تبويب ${idx + 1}" } ?: "تبويب ${idx + 1}"
                text = if (tabs.size > 1) "$title  ×" else title
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(if (idx == activeIndex) Color.parseColor("#E50914") else Color.parseColor("#24262E"))
                setOnClickListener { switchToTab(idx) }
                setOnLongClickListener {
                    closeTab(idx)
                    true
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            ).apply { rightMargin = 8 }
            tabsBar.addView(chip, lp)
        }
    }

    private fun loadUrlOrSearch(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${android.net.Uri.encode(trimmed)}"
        }
        currentWebView()?.loadUrl(target)
    }

    private fun currentWebView(): WebView? = tabs.getOrNull(activeIndex)

    override fun onPause() {
        super.onPause()
        saveSession()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val wv = currentWebView()
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            super.onBackPressed()
        }
    }
}
