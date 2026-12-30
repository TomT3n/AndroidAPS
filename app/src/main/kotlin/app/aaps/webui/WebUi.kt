package app.aaps.webui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aaps.R
import app.aaps.core.ui.compose.AapsSpacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream

internal const val HOST = "home.invalid"

/** Lower than this, in the pixels of the page, there is no room for anything. */
private const val MIN_HEIGHT = 200
private const val LATE_MS = 10_000L

/**
 * The home page: the files in `assets/ui`, shown in a web view.
 *
 * The view never reaches the internet. Every request is answered here from the assets, all others get an empty answer, and
 * it cannot leave its page. So only the page that comes with the app can use the bridge.
 *
 * The page lives as long as the activity, not as long as the screen: after a visit to another screen it is there at once,
 * at the same place.
 */
class WebUiPage(private val context: Context, private val scope: CoroutineScope, private val controller: WebUiController, private val host: WebUiController.Host) {

    /** Counts the pages that were made. */
    var generation by mutableIntStateOf(0)
        private set
    var ready by mutableStateOf(false)
        private set
    var deep by mutableStateOf(false)
        private set

    /** The page has drawn itself, and there was room for it. */
    var drawn by mutableStateOf(false)
        private set

    /** The last error of the page, for the message when it does not come up. */
    var problem by mutableStateOf("")
        private set
    private var made: WebView? = null

    val view: WebView
        get() = made ?: WebView(context).also { page ->
            made = page
            // A web view that wraps its content tells the page that the window is 0 high, and then nothing of it can be seen
            page.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setUp(page)
            page.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) problem = "${message.message()} (${message.sourceId().substringAfterLast('/')}:${message.lineNumber()})"
                    return true
                }
            }
            page.webViewClient = LocalPageClient(onGone = ::startAgain)
            page.addJavascriptInterface(Bridge(scope = scope, controller = controller, host = host, page = page, onReady = { ready = true }, onDeep = { deep = it }, onDrawn = { height -> if (height >= MIN_HEIGHT) drawn = true else problem = "height $height" }), "AAPS")
            page.loadUrl("https://$HOST/${controller.design.page}")
        }

    /** The system can end the process of the web view to free memory. The page is then made again. */
    fun startAgain() {
        close()
        generation++
    }

    fun close() {
        ready = false
        deep = false
        drawn = false
        problem = ""
        made?.let { page ->
            (page.parent as? ViewGroup)?.removeView(page)
            page.removeJavascriptInterface("AAPS")
            page.destroy()
        }
        made = null
    }
}

@Composable
fun WebUi(page: WebUiPage, controller: WebUiController, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        key(page.generation) {
            Page(page, controller)
            if (!page.drawn) Waiting(page, controller)
        }
    }
}

/** What the user sees until the page is there. Never an empty screen: after some seconds it says what is wrong. */
@Composable
private fun BoxScope.Waiting(page: WebUiPage, controller: WebUiController) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LATE_MS)
        late = true
    }
    if (!late) CircularProgressIndicator(Modifier.align(Alignment.Center))
    else Column(Modifier.align(Alignment.Center).padding(AapsSpacing.xxLarge), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AapsSpacing.large)) {
        Text(stringResource(R.string.home_page_missing), color = MaterialTheme.colorScheme.onBackground)
        if (page.problem.isNotEmpty()) Text(page.problem, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Button(onClick = page::startAgain) { Text(stringResource(R.string.home_page_again)) }
        if (controller.design != HomeDesign.ORIGINAL) TextButton(onClick = { controller.useOriginalDesign(); page.startAgain() }) { Text(stringResource(R.string.home_page_original)) }
    }
}

@Composable
private fun Page(home: WebUiPage, controller: WebUiController) {
    val view = remember { home.view }
    val ready = home.ready
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    // Not the keyboard: the page already ends above it
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val dark = isSystemInDarkTheme()
    val top = with(density) { insets.getTop(density).toDp().value }
    val bottom = with(density) { insets.getBottom(density).toDp().value }

    BackHandler(enabled = home.deep) { view.evaluateJavascript("onTilbake()", null) }

    LaunchedEffect(ready, top, bottom) {
        if (ready) view.evaluateJavascript("onKant($top,$bottom)", null)
    }
    LaunchedEffect(ready, dark) {
        if (ready) view.evaluateJavascript("onMork($dark)", null)
    }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Default) {
                controller.states().collect { state -> withContext(Dispatchers.Main) { view.evaluateJavascript("onTilstand(${asText(state)})", null) } }
            }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { view.also { (it.parent as? ViewGroup)?.removeView(it) } }
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun setUp(page: WebView) {
    page.settings.apply {
        javaScriptEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        domStorageEnabled = false
        setSupportZoom(false)
        // The size of the text follows the page, which is made for one hand. The zoom of the phone still works
        textZoom = 100
    }
    page.setBackgroundColor(Color.TRANSPARENT)
    page.overScrollMode = WebView.OVER_SCROLL_NEVER
    page.isVerticalScrollBarEnabled = false
    // A long press selects text in a web view, and would disturb the "hold" buttons
    page.isLongClickable = false
    page.setOnLongClickListener { true }
    page.isHapticFeedbackEnabled = true
}

/** The name of each method is used by `app.js`. */
private class Bridge(
    private val scope: CoroutineScope,
    private val controller: WebUiController,
    private val host: WebUiController.Host,
    private val page: WebView,
    private val onReady: () -> Unit,
    private val onDeep: (Boolean) -> Unit,
    private val onDrawn: (Int) -> Unit
) {

    @JavascriptInterface
    fun klar() {
        page.post { onReady() }
    }

    @JavascriptInterface
    fun dyp(deep: Boolean) {
        page.post { onDeep(deep) }
    }

    @JavascriptInterface
    fun tegnet(height: Int) {
        page.post { onDrawn(height) }
    }

    @JavascriptInterface
    fun tikk() {
        page.post { page.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    @JavascriptInterface
    fun call(id: Int, method: String, arguments: String) {
        scope.launch {
            val answer = controller.call(method, arguments, host)
            withContext(Dispatchers.Main) { page.evaluateJavascript("onSvar($id,${asText(answer)})", null) }
        }
    }
}

/** As a text in JavaScript. Two line characters are allowed in JSON, but not in every script. */
internal fun asText(json: String): String = JsonPrimitive(json).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

internal open class LocalPageClient(private val onGone: () -> Unit) : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val name = request.url.takeIf { it.scheme == "https" && it.host == HOST }?.path.orEmpty().removePrefix("/")
        val type = TYPES[name.substringAfterLast('.')]
        val file = if (type == null || !NAME.matches(name)) null else runCatching { view.context.assets.open("ui/$name") }.getOrNull()
        return if (file == null) WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        else WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to POLICY, "Cache-Control" to "no-store"), file)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        view.post(onGone)
        return true
    }

    private companion object {

        val NAME = Regex("[A-Za-z_-]+\\.[a-z0-9]+")
        val TYPES = mapOf("html" to "text/html", "css" to "text/css", "js" to "text/javascript", "svg" to "image/svg+xml", "woff2" to "font/woff2")
        const val POLICY = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'"
    }
}
