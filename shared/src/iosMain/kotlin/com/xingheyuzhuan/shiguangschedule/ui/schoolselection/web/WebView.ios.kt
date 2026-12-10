package com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.cValue
import platform.CoreGraphics.CGRect
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.UIKit.UIView
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration

actual val isDesktopPlatform: Boolean = false

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // iOS 由导航控制器/系统手势处理返回；当前 Compose 页面不拦截返回手势。
}

private const val BRIDGE_HANDLER_NAME = "shiguangBridge"

/**
 * 让学校教务网页以桌面浏览器 UA 渲染。部分教务系统会根据 UA 选择移动版或桌面版页面。
 */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
        "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"

@OptIn(ExperimentalForeignApi::class)
private fun emptyRect() = cValue<CGRect> {
    origin.x = 0.0
    origin.y = 0.0
    size.width = 0.0
    size.height = 0.0
}

/**
 * iOS 的 WKWebView 控制器。
 *
 * WebView 是 iOS 自带的网页渲染组件；这里把网页、JS 和共享层的 WebBridgeHandler 接起来，
 * 因此嘉大教务系统的登录页和课程导入脚本可以复用 Android 版本的逻辑。
 */
@OptIn(ExperimentalForeignApi::class)
private class IosWebViewController : WebViewController {
    private var webView: WKWebView? = null
    private var delegate: IosWebViewDelegate? = null
    private var currentUserAgent: String? = null

    override val currentUrl: String
        get() = webView?.URL?.absoluteString ?: ""

    fun createWebView(
        bridgeHandler: WebBridgeHandler,
        onProgressChange: (Float) -> Unit,
        onTitleChange: (String) -> Unit
    ): WKWebView {
        webView?.let { return it }

        val userContentController = WKUserContentController()
        val configuration = WKWebViewConfiguration().apply {
            this.userContentController = userContentController
        }
        val createdWebView = WKWebView(frame = emptyRect(), configuration = configuration)
        val createdDelegate = IosWebViewDelegate(
            bridgeHandler = bridgeHandler,
            onProgressChange = onProgressChange,
            onTitleChange = onTitleChange
        )

        userContentController.addScriptMessageHandler(
            scriptMessageHandler = createdDelegate,
            name = BRIDGE_HANDLER_NAME
        )
        createdWebView.navigationDelegate = createdDelegate
        createdWebView.allowsBackForwardNavigationGestures = true

        webView = createdWebView
        delegate = createdDelegate
        return createdWebView
    }

    fun updateCallbacks(
        bridgeHandler: WebBridgeHandler,
        onProgressChange: (Float) -> Unit,
        onTitleChange: (String) -> Unit
    ) {
        delegate?.updateCallbacks(bridgeHandler, onProgressChange, onTitleChange)
    }

    fun loadUrlIfNeeded(url: String) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isBlank()) return
        if (currentUrl == trimmedUrl) return

        val targetUrl = NSURL(string = trimmedUrl)
        webView?.loadRequest(NSURLRequest(uRL = targetUrl))
    }

    fun updateUserAgent(isDesktopMode: Boolean) {
        val desiredUserAgent = if (isDesktopMode) DESKTOP_USER_AGENT else null
        if (desiredUserAgent == currentUserAgent) return

        currentUserAgent = desiredUserAgent
        webView?.customUserAgent = desiredUserAgent
        if (webView?.URL != null) {
            webView?.reload()
        }
    }

    fun dispose() {
        val currentWebView = webView ?: return
        currentWebView.configuration.userContentController
            .removeScriptMessageHandlerForName(BRIDGE_HANDLER_NAME)
        currentWebView.stopLoading()
        currentWebView.navigationDelegate = null
        webView = null
        delegate = null
    }

    override fun reload() {
        webView?.reload()
    }

    override fun goBack(): Boolean {
        val currentWebView = webView ?: return false
        if (!currentWebView.canGoBack) return false
        currentWebView.goBack()
        return true
    }

    override fun canGoBack(): Boolean = webView?.canGoBack == true

    override fun setDevToolsEnabled(enabled: Boolean) {
        // iOS 的 Web Inspector 由 Xcode/系统设置控制，不在运行时强行打开。
    }

    override fun executeScript(jsCode: String) {
        val currentWebView = webView ?: return
        val script = if (jsCode.contains("_shiguangBridgeInjected")) {
            jsCode
        } else {
            "$JS_BRIDGE_INIT\n$jsCode"
        }
        currentWebView.evaluateJavaScript(script, completionHandler = null)
    }

    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        val currentWebView = webView
        if (currentWebView == null) {
            callback?.invoke(null)
            return
        }

        val finalScript = if (script.contains("_shiguangBridgeInjected")) {
            script
        } else {
            "$JS_BRIDGE_INIT\n$script"
        }
        currentWebView.evaluateJavaScript(finalScript) { value, _ ->
            callback?.invoke(value?.toString())
        }
    }
}

/**
 * WKWebView 的代理对象，同时接收网页发来的 JS Bridge 消息和页面加载回调。
 * UIView 是 NSObject 的 UIKit 子类，可以作为 Objective-C delegate 被 WebKit 保留。
 */
@OptIn(ExperimentalForeignApi::class)
private class IosWebViewDelegate(
    private var bridgeHandler: WebBridgeHandler,
    private var onProgressChange: (Float) -> Unit,
    private var onTitleChange: (String) -> Unit
) : UIView(frame = emptyRect()),
    WKNavigationDelegateProtocol,
    WKScriptMessageHandlerProtocol {

    fun updateCallbacks(
        bridgeHandler: WebBridgeHandler,
        onProgressChange: (Float) -> Unit,
        onTitleChange: (String) -> Unit
    ) {
        this.bridgeHandler = bridgeHandler
        this.onProgressChange = onProgressChange
        this.onTitleChange = onTitleChange
    }

    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage
    ) {
        val messageBody = didReceiveScriptMessage.body as? String ?: return
        bridgeHandler.onMessageReceived(messageBody)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didStartProvisionalNavigation: WKNavigation?
    ) {
        onProgressChange(0.05f)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didCommitNavigation: WKNavigation?
    ) {
        onProgressChange(0.35f)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFinishNavigation: WKNavigation?
    ) {
        onProgressChange(1.0f)
        onTitleChange(webView.title.orEmpty())
        // 每次页面导航都会创建新的 JS 全局对象，需要重新挂载桥接对象。
        webView.evaluateJavaScript(JS_BRIDGE_INIT, completionHandler = null)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFailProvisionalNavigation: WKNavigation?,
        withError: NSError
    ) {
        onProgressChange(1.0f)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFailNavigation: WKNavigation?,
        withError: NSError
    ) {
        onProgressChange(1.0f)
    }
}

@Composable
actual fun rememberWebViewController(): WebViewController =
    remember { IosWebViewController() }

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlatformWebView(
    modifier: Modifier,
    url: String,
    isDesktopMode: Boolean,
    isDevToolsEnabled: Boolean,
    controller: WebViewController,
    bridgeHandler: WebBridgeHandler,
    onProgressChange: (Float) -> Unit,
    onTitleChange: (String) -> Unit,
    onNavigateToSchedule: () -> Unit
) {
    val iosController = controller as? IosWebViewController ?: return

    DisposableEffect(iosController) {
        onDispose { iosController.dispose() }
    }

    UIKitView(
        modifier = modifier,
        factory = {
            iosController.createWebView(
                bridgeHandler = bridgeHandler,
                onProgressChange = onProgressChange,
                onTitleChange = onTitleChange
            )
        },
        update = {
            iosController.updateCallbacks(
                bridgeHandler = bridgeHandler,
                onProgressChange = onProgressChange,
                onTitleChange = onTitleChange
            )
            iosController.updateUserAgent(isDesktopMode)
            iosController.loadUrlIfNeeded(url)
        }
    )
}
