// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.parsing

import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class FiveLadPage(private val webView: WebView) {
    private var closed = false

    suspend fun catalog(url: String, artistPage: Boolean) = withContext(Dispatchers.Main.immediate) {
        // 5lad keeps the catalog and artist pages in different sections of the level0 menu.
        val index = if (artistPage) 8 else 7
        val html = loadHtml(url, "level0", index)
        withContext(Dispatchers.Default) { SongPageParser.fiveLadCatalog(html, artistPage) }
    }

    suspend fun song(url: String) = withContext(Dispatchers.Main.immediate) {
        val html = loadHtml(url, "textofsong", 0)
        withContext(Dispatchers.Default) { SongPageParser.fiveLadSong(html) }
    }

    private suspend fun loadHtml(url: String, className: String, index: Int): String {
        webView.settings.javaScriptEnabled = true
        val script = "document.getElementsByClassName('$className')[$index]?.innerHTML ?? null"
        try {
            return withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine { continuation ->
                    var started = false
                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                            started = true
                        }

                        override fun onPageFinished(view: WebView, finishedUrl: String) {
                            if (!continuation.isActive || !started || view.url != finishedUrl) return
                            view.evaluateJavascript(script) { encoded ->
                                if (!continuation.isActive) return@evaluateJavascript
                                val html = encoded?.let {
                                    runCatching { JSONTokener(it).nextValue() }.getOrNull() as? String
                                }
                                if (html == null) {
                                    fail("Missing 5lad section: $className[$index]")
                                } else {
                                    continuation.resume(html)
                                }
                            }
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) fail(error.description.toString())
                        }

                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                            if (request.isForMainFrame) fail("HTTP ${error.statusCode}")
                        }

                        private fun fail(message: String) {
                            if (continuation.isActive) continuation.resumeWithException(IOException(message))
                        }
                    }
                    webView.loadUrl(url)
                }
            } ?: throw IOException("Timed out loading $url")
        } finally {
            if (!closed) {
                webView.stopLoading()
                webView.webViewClient = WebViewClient()
            }
        }
    }

    fun close() {
        closed = true
        webView.stopLoading()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }
}
