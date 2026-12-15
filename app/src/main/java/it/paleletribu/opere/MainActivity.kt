package it.paleletribu.opere

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

// La pagina sta su GitHub Pages: si aggiorna da sola, senza reinstallare l'app
private const val PAGINA = "https://paleletribu.github.io/FCIM/"
private const val ULTIMO_APK = "https://github.com/paleletribu/FCIM/releases/latest/download/Opere.apk"

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView

    inner class Ponte {
        // La pagina lo chiama quando si preme indietro dalla home
        @JavascriptInterface
        fun esci() { runOnUiThread { finish() } }

        // Numero della versione installata (lo stesso "mk-N" delle release su GitHub)
        @JavascriptInterface
        fun versione(): Int = packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()

        // Scarica l'ultimo APK e apre l'installazione di Android
        @JavascriptInterface
        fun aggiorna() { runOnUiThread { scaricaApk() } }
    }

    private var scarico = false

    private fun esito(errore: String) {
        val js = "window.opereAgg&&window.opereAgg(" + org.json.JSONObject.quote(errore) + ")"
        runOnUiThread { web.evaluateJavascript(js, null) }
    }

    private fun scaricaApk() {
        if (scarico) return
        if (!packageManager.canRequestPackageInstalls()) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            esito("permesso"); return
        }
        scarico = true
        Thread {
            try {
                val f = File(File(cacheDir, "agg").apply { mkdirs() }, "Opere.apk")
                val c = URL(ULTIMO_APK).openConnection() as HttpURLConnection
                c.connectTimeout = 20000; c.readTimeout = 30000
                try {
                    check(c.responseCode == 200) { "risposta ${c.responseCode}" }
                    c.inputStream.use { e -> f.outputStream().use { e.copyTo(it) } }
                } finally { c.disconnect() }
                val uri = FileProvider.getUriForFile(this, "$packageName.file", f)
                runOnUiThread {
                    startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
                esito("")
            } catch (e: Exception) {
                esito(e.message ?: e.javaClass.simpleName)
            } finally { scarico = false }
        }.start()
    }

    private fun paginaErrore(view: WebView, codice: String) {
        view.loadDataWithBaseURL(null, "<meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#1F3A5F;color:#fff;text-align:center;padding:40px 20px'>" +
            "<h2>Non riesco ad aprire l'app</h2><p>$codice</p><p>Controlla internet e riprova.</p>" +
            "<p><a href='$PAGINA' style='display:inline-block;background:#fff;color:#1F3A5F;padding:12px 22px;border-radius:12px;text-decoration:none'>Riprova</a></p></body>", "text/html", "utf-8", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(stato: Bundle?) {
        super.onCreate(stato)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#1F3A5F"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Niente copia vecchia in memoria: la pagina è piccola e deve essere sempre quella nuova
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        web.addJavascriptInterface(Ponte(), "OpereNative")
        web.webViewClient = object : WebViewClient() {
            // Solo la pagina di Opere si apre qui dentro; il resto (siti, mail, telefono) fuori
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.toString().startsWith(PAGINA)) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, url)) } catch (_: Exception) {}
                return true
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, r: WebResourceResponse) {
                if (request.isForMainFrame && r.statusCode >= 400) paginaErrore(view, "Errore " + r.statusCode)
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                if (request.isForMainFrame && request.url.toString().startsWith(PAGINA)) paginaErrore(view, "Nessuna connessione")
            }
        }
        val cornice = FrameLayout(this)
        cornice.setBackgroundColor(Color.parseColor("#1F3A5F"))
        cornice.addView(web)
        ViewCompat.setOnApplyWindowInsetsListener(cornice) { vista, margini ->
            val b = margini.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            vista.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(cornice)
        // Indietro: la pagina riporta alla home; solo dalla home si esce
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
        web.loadUrl(PAGINA)
    }
}
