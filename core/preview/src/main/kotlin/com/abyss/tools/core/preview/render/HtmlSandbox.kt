package com.abyss.tools.core.preview.render

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/**
 * N-FPV-007 · HTML 沙箱（全模块唯一的 WebView 路径）。
 *
 * 五重锁（与规格书一致，缺一不可）：
 *  1. [WebSettings.setBlockNetworkLoads] = true —— 物理上不发起网络请求；
 *  2. [WebSettings.setJavaScriptEnabled] = false —— 默认关闭脚本；
 *  3. [WebViewClient.shouldInterceptRequest] —— 非 data: 资源一律返回空响应；
 *  4. [WebViewClient.shouldOverrideUrlLoading] —— 外链一律拦截，不离开页面；
 *  5. 关闭 file / content 访问与跨源访问。
 *
 * 加载方式只用 [WebView.loadDataWithBaseURL]（base URL 传 null），
 * 绝不调用 loadUrl 加载远程地址。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlSandbox(
    html: String,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.blockNetworkLoads = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.allowFileAccessFromFileURLs = false
                settings.allowUniversalAccessFromFileURLs = false
                settings.domStorageEnabled = false
                settings.setSupportMultipleWindows(false)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        val url = request.url.toString()
                        return if (url.startsWith("data:")) {
                            null
                        } else {
                            WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean = true
                }
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        update = { view -> view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) },
        onRelease = { view -> view.destroy() },
    )
}
