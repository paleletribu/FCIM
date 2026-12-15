package it.paleletribu.opere

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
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
private const val PAGINA = "https://paleletribu.github.io/opere/"

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView

    inner class Ponte {
        // La pagina lo chiama quando si preme indietro dalla home
        @JavascriptInterface
        fun esci() { runOnUiThread { finish() } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(stato: Bundle?) {
        super.onCreate(stato)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#1F3A5F"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Ponte(), "OpereNative")
        web.webViewClient = object : WebViewClient() {
            // Solo la pagina di Opere si apre qui dentro; il resto (siti, mail, telefono) fuori
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.toString().startsWith(PAGINA)) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, url)) } catch (_: Exception) {}
                return true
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
