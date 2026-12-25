package com.sameer.jarviswake

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.View
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ProgressBar
import android.view.inputmethod.InputMethodManager
import android.content.Context
import java.net.URLEncoder
import org.json.JSONTokener

class BrowserActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var addressBar: EditText
    private lateinit var progress: ProgressBar
    private lateinit var pageStatus: TextView
    private var currentPageText: String = ""
    private var currentReadPosition: Int = 0


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(5, 5, 5, 5)
        }

        fun navButton(label: String, action: () -> Unit): Button {
            return Button(this).apply {
                text = label
                textSize = 12f
                setPadding(2, 2, 2, 2)
                setOnClickListener { action() }
            }
        }

        toolbar.addView(navButton("←") {
            if (webView.canGoBack()) webView.goBack()
        })

        toolbar.addView(navButton("→") {
            if (webView.canGoForward()) webView.goForward()
        })

        toolbar.addView(navButton("↻") {
            webView.reload()
        })

        toolbar.addView(navButton("STOP") {
            stopPageReading()
        })

        addressBar = EditText(this).apply {
            hint = "Search or enter website"
            setSingleLine(true)
            textSize = 14f
            imeOptions = EditorInfo.IME_ACTION_GO
        }

        toolbar.addView(
            addressBar,
            LinearLayout.LayoutParams(0, 55, 1f)
        )

        toolbar.addView(navButton("GO") {
            loadAddress()
        })

        addressBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadAddress()
                true
            } else false
        }

        progress = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        pageStatus = TextView(this).apply {
            text = "JARVIS Browser ready"
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(8, 3, 8, 3)
        }

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(
                    view: WebView?,
                    url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    addressBar.setText(url ?: "")
                    pageStatus.text = "Loading..."
                    currentPageText = ""
                    currentReadPosition = 0
                    this@BrowserActivity.progress.visibility = View.VISIBLE
                }

                override fun onPageFinished(
                    view: WebView?,
                    url: String?
                ) {
                    addressBar.setText(url ?: "")
                    pageStatus.text = view?.title ?: "Page loaded"
                    this@BrowserActivity.progress.visibility = View.GONE
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(
                    view: WebView?,
                    newProgress: Int
                ) {
                    this@BrowserActivity.progress.progress = newProgress
                }
            }
        }

        root.addView(toolbar)
        root.addView(progress)
        root.addView(pageStatus)
        root.addView(
            webView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        handleBrowserIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        handleBrowserIntent(intent)
    }

    private fun handleBrowserIntent(source: Intent) {
        val action = source.getStringExtra("browser_action") ?: "open"
        val url = source.getStringExtra("url")
        val linkText = source.getStringExtra("link_text").orEmpty()

        when (action) {
            "open" -> {
                if (!url.isNullOrBlank()) webView.loadUrl(url)
                else if (webView.url.isNullOrBlank())
                    webView.loadUrl("https://www.google.com")
            }
            "back" -> if (webView.canGoBack()) webView.goBack()
            "forward" -> if (webView.canGoForward()) webView.goForward()
            "refresh" -> webView.reload()
            "scroll_down" -> webView.evaluateJavascript(
                "window.scrollBy(0, Math.max(400, window.innerHeight * 0.7));", null
            )
            "scroll_up" -> webView.evaluateJavascript(
                "window.scrollBy(0, -Math.max(400, window.innerHeight * 0.7));", null
            )
            "click_link" -> clickPageLink(linkText)
            "read_page" -> readCurrentPage()
            "read_more" -> speakNextChunk()
        }
    }

    private fun readCurrentPage() {
        if (webView.url.isNullOrBlank()) {
            pageStatus.text = "Pehle koi website kholo"
            return
        }

        val script = """
            (function() {
                var title = document.title || '';
                var text = document.body ? document.body.innerText : '';
                text = text.replace(/\s+/g, ' ').trim();
                return (title ? title + '. ' : '') + text.slice(0, 12000);
            })();
        """.trimIndent()

        webView.evaluateJavascript(script) { result ->
            try {
                val pageText = (JSONTokener(result ?: "\"\"").nextValue() as? String)
                    ?.trim().orEmpty()

                if (pageText.isBlank()) {
                    pageStatus.text = "Is page par padhne layak text nahi mila"
                    return@evaluateJavascript
                }

                currentPageText = pageText
                currentReadPosition = 0
                speakNextChunk()
            } catch (e: Exception) {
                pageStatus.text = "Page ka text nahi padh paya"
                android.util.Log.e("JARVIS_BROWSER", "Page reading failed", e)
            }
        }
    }

    private fun speakNextChunk() {
        if (currentPageText.isBlank()) {
            pageStatus.text = "Pehle page padho"
            return
        }

        if (currentReadPosition >= currentPageText.length) {
            pageStatus.text = "Page ka text poora ho gaya"
            return
        }

        val start = currentReadPosition
        var end = minOf(start + 1800, currentPageText.length)

        if (end < currentPageText.length) {
            val boundary = currentPageText.lastIndexOf(' ', end)
            if (boundary > start + 200) end = boundary
        }

        val chunk = currentPageText.substring(start, end).trim()
        currentReadPosition = end

        if (chunk.isBlank()) {
            pageStatus.text = "Aage padhne ke liye text nahi mila"
            return
        }

        pageStatus.text =
            if (currentReadPosition < currentPageText.length)
                "JARVIS padh raha hai... Agla hissa sunne ke liye 'aage padho' bolo."
            else
                "JARVIS aakhri hissa padh raha hai..."

        try {
            val serviceIntent = Intent(this, JarvisService::class.java).apply {
                putExtra("browser_speak_text", chunk)
            }
            startService(serviceIntent)
        } catch (e: Exception) {
            pageStatus.text = "JARVIS service tak text nahi bhej paya"
            android.util.Log.e("JARVIS_BROWSER", "Speech service failed", e)
        }
    }

    private fun clickPageLink(requestedText: String) {
        val safeText = org.json.JSONObject.quote(requestedText.trim())
        val script = """
            (function() {
                var wanted = $safeText.toLowerCase();
                var links = Array.from(document.querySelectorAll('a[href]'))
                    .filter(function(a) {
                        var r = a.getBoundingClientRect();
                        var s = window.getComputedStyle(a);
                        return r.width > 0 && r.height > 0 &&
                            s.display !== 'none' && s.visibility !== 'hidden';
                    });

                if (!links.length) return 'NO_LINK';
                var chosen = wanted ? links.find(function(a) {
                    var label = ((a.innerText || '') + ' ' +
                        (a.getAttribute('aria-label') || '') + ' ' +
                        (a.getAttribute('title') || '') + ' ' +
                        (a.href || '')).toLowerCase();
                    return label.includes(wanted);
                }) : links[0];

                if (!chosen) return 'NOT_FOUND';
                chosen.click();
                return 'OPENED';
            })();
        """.trimIndent()

        webView.evaluateJavascript(script) { result ->
            val status = try {
                JSONTokener(result ?: "\"\"").nextValue() as? String ?: ""
            } catch (_: Exception) { "" }

            pageStatus.text = when (status) {
                "OPENED" -> "Link khol raha hoon..."
                "NO_LINK" -> "Is page par koi visible link nahi mila"
                "NOT_FOUND" -> "Aapka bataya hua link nahi mila"
                else -> "Link open nahi ho paya"
            }
        }
    }

    private fun stopPageReading() {
        try {
            val serviceIntent = Intent(this, JarvisService::class.java).apply {
                putExtra("browser_stop_speech", true)
            }
            startService(serviceIntent)
            pageStatus.text = "Reading stopped"
        } catch (e: Exception) {
            pageStatus.text = "Reading stop nahi ho payi"
            android.util.Log.e("JARVIS_BROWSER", "Stop reading failed", e)
        }
    }

    private fun loadAddress() {
        val text = addressBar.text.toString().trim()
        if (text.isEmpty()) return

        val url = when {
            text.startsWith("https://") || text.startsWith("http://") -> text
            text.contains(" ") || !text.contains(".") ->
                "https://www.google.com/search?q=" +
                    URLEncoder.encode(text, "UTF-8")
            else -> "https://$text"
        }

        webView.loadUrl(url)

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
            as InputMethodManager
        imm.hideSoftInputFromWindow(addressBar.windowToken, 0)
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }
}
