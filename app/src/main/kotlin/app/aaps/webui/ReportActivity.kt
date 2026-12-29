package app.aaps.webui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import app.aaps.R
import app.aaps.core.ui.compose.AapsSpacing
import java.io.File
import java.time.LocalDate

/**
 * Shows the report for the clinic, and lets Android print it or save it as a PDF. The report comes in a file: it is too
 * large for an intent. The file goes when the screen is closed.
 */
class ReportActivity : ComponentActivity() {

    private var page: WebView? = null
    private var drawn by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val report = file(this).takeIf { it.exists() }?.readText() ?: return finish()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
                    AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { context -> makePage(context, report) })
                    Row(Modifier.fillMaxWidth().padding(AapsSpacing.large), horizontalArrangement = Arrangement.spacedBy(AapsSpacing.large)) {
                        OutlinedButton(onClick = ::finish, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.report_close)) }
                        Button(onClick = ::print, enabled = drawn, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.report_save)) }
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makePage(context: Context, report: String) = WebView(context).also { view ->
        page = view
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = 100
        }
        view.webViewClient = object : LocalPageClient(onGone = ::finish) {
            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript("lagRapport(JSON.parse(${asText(report)}))") { drawn = true }
            }
        }
        view.loadUrl("https://$HOST/rapport.html")
    }

    private fun print() {
        val view = page ?: return
        val name = "Diabetes report ${LocalDate.now()}"
        val paper = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setMinMargins(PrintAttributes.Margins.NO_MARGINS).setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setResolution(PrintAttributes.Resolution("report", "report", 600, 600)).build()
        getSystemService(PrintManager::class.java).print(name, view.createPrintDocumentAdapter(name), paper)
    }

    override fun onDestroy() {
        page?.destroy()
        page = null
        if (isFinishing) file(this).delete()
        super.onDestroy()
    }

    companion object {

        private fun file(context: Context) = File(context.cacheDir, "report.json")

        fun show(context: Context, report: String) {
            file(context).writeText(report)
            context.startActivity(Intent(context, ReportActivity::class.java))
        }
    }
}
