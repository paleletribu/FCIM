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

        // Entra nell'area di gestione del sito (fcim.it). Utente e password non vengono salvati:
        // vanno solo a fcim.it e la sessione resta in memoria finché l'app è aperta.
        @JavascriptInterface
        fun cmsLogin(utente: String, password: String) {
            Thread {
                var ok = false
                var msg = ""
                try {
                    ok = cmsAccedi(utente, password)
                    if (!ok) msg = "Utente o password non corretti"
                } catch (e: Exception) {
                    msg = "Non riesco a collegarmi al sito (" + (e.message ?: e.javaClass.simpleName) + ")"
                }
                cmsEsito(ok, msg)
            }.start()
        }

        // Esce dal sito e dimentica la sessione
        @JavascriptInterface
        fun cmsEsci() { cmsCookie.clear(); cmsDimentica() }

        // Elenco eventi del sito: restituisce la pagina HTML, la legge l'app
        @JavascriptInterface
        fun cmsEventi() {
            Thread { cmsLista("lista") }.start()
        }

        // Apre la pagina di modifica di un evento (la legge l'app)
        @JavascriptInterface
        fun cmsApri(id: String) {
            Thread {
                try {
                    if (!Regex("^[0-9]{1,9}$").matches(id)) { cmsRis("apri", false, "Numero evento non valido"); return@Thread }
                    val (c, p) = cmsRichiesta(CMS + "desk.php?m=36&mi=13&idNews=" + id, null)
                    val ok = c == 200 && p.contains("titolo[it]")
                    cmsRis("apri", ok, if (ok) p else "Non riesco ad aprire l’evento (forse non è tuo)")
                } catch (e: Exception) { cmsRis("apri", false, "Non riesco a collegarmi al sito") }
            }.start()
        }

        // Salva un evento rimandando al sito tutti i campi del modulo (coppie nome/valore in JSON), poi rilegge la pagina
        @JavascriptInterface
        fun cmsSalva(id: String, coppieJson: String) {
            Thread {
                try {
                    if (!Regex("^[0-9]{1,9}$").matches(id)) { cmsRis("salva", false, "Numero evento non valido"); return@Thread }
                    val arr = org.json.JSONArray(coppieJson)
                    val conf = "----OpereBoundary" + System.currentTimeMillis()
                    val out = java.io.ByteArrayOutputStream()
                    for (i in 0 until arr.length()) {
                        val kv = arr.getJSONArray(i)
                        val h = "--" + conf + "\r\nContent-Disposition: form-data; name=\"" + kv.getString(0).replace("\"", "%22") + "\"\r\n\r\n"
                        out.write(h.toByteArray(Charsets.UTF_8)); out.write(kv.getString(1).toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
                    }
                    out.write(("--" + conf + "--\r\n").toByteArray())
                    val c = URL(CMS + "desk.php?m=36&mi=13&idNews=" + id).openConnection() as HttpURLConnection
                    c.connectTimeout = 20000; c.readTimeout = 40000; c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Opere")
                    c.setRequestProperty("Cookie", cmsCookie.entries.joinToString("; ") { it.key + "=" + it.value })
                    c.setRequestProperty("Referer", CMS + "desk.php?m=36&mi=13&idNews=" + id)
                    c.requestMethod = "POST"; c.doOutput = true
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + conf)
                    c.outputStream.use { it.write(out.toByteArray()) }
                    val codice = c.responseCode
                    c.disconnect()
                    if (codice >= 400) { cmsRis("salva", false, "Il sito ha risposto con errore " + codice); return@Thread }
                    val (c2, p) = cmsRichiesta(CMS + "desk.php?m=36&mi=13&idNews=" + id, null)
                    cmsRis("salva", c2 == 200, if (c2 == 200) p else "Salvato, ma non riesco a ricontrollare")
                } catch (e: Exception) { cmsRis("salva", false, "Non riesco a collegarmi al sito") }
            }.start()
        }

        // Lettura di una pagina del modulo eventi (solo indirizzi del modulo 36 consentiti)
        @JavascriptInterface
        fun cmsGet(tag: String, rel: String) {
            Thread {
                try {
                    if (!cmsRelOk(rel)) { cmsRis(tag, false, "Indirizzo non valido"); return@Thread }
                    val (c, p) = cmsRichiesta(CMS + rel, null)
                    val ok = c == 200 && !p.contains("type=\"password\"")
                    cmsRis(tag, ok, if (ok) p else (if (c == 200) "Sessione scaduta: esci e rientra" else "Errore " + c))
                } catch (e: Exception) { cmsRis(tag, false, "Non riesco a collegarmi al sito") }
            }.start()
        }

        // Invio di un modulo del modulo eventi (nuovo evento mi=12 o modifica mi=13): coppie nome/valore in JSON
        @JavascriptInterface
        fun cmsPost(tag: String, rel: String, coppieJson: String) {
            Thread {
                try {
                    if (!cmsRelOk(rel) || rel.contains("mi=11")) { cmsRis(tag, false, "Indirizzo non valido"); return@Thread }
                    val arr = org.json.JSONArray(coppieJson)
                    val conf = "----OpereBoundary" + System.currentTimeMillis()
                    val out = java.io.ByteArrayOutputStream()
                    for (i in 0 until arr.length()) {
                        val kv = arr.getJSONArray(i)
                        val h = "--" + conf + "\r\nContent-Disposition: form-data; name=\"" + kv.getString(0).replace("\"", "%22") + "\"\r\n\r\n"
                        out.write(h.toByteArray(Charsets.UTF_8)); out.write(kv.getString(1).toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
                    }
                    out.write(("--" + conf + "--\r\n").toByteArray())
                    val c = URL(CMS + rel).openConnection() as HttpURLConnection
                    c.connectTimeout = 20000; c.readTimeout = 40000; c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Opere")
                    c.setRequestProperty("Cookie", cmsCookie.entries.joinToString("; ") { it.key + "=" + it.value })
                    c.setRequestProperty("Referer", CMS + rel)
                    c.requestMethod = "POST"; c.doOutput = true
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + conf)
                    c.outputStream.use { it.write(out.toByteArray()) }
                    val codice = c.responseCode
                    val corpo = if (codice < 400 && codice !in 300..399) c.inputStream.bufferedReader().readText() else ""
                    c.disconnect()
                    cmsRis(tag, codice < 400, if (codice < 400) corpo else "Il sito ha risposto con errore " + codice)
                } catch (e: Exception) { cmsRis(tag, false, "Non riesco a collegarmi al sito") }
            }.start()
        }

        // Carica un'immagine (img) o un PDF (pdf) su un evento: il file arriva in base64
        @JavascriptInterface
        fun cmsUp(tag: String, kind: String, id: String, nomeFile: String, titolo: String, b64: String) {
            Thread {
                try {
                    val img = kind == "img"
                    if (!Regex("^[0-9]{1,9}$").matches(id) || (!img && kind != "pdf")) { cmsRis(tag, false, "Richiesta non valida"); return@Thread }
                    val rel = "assets/js/uploader/php/index.php?cartella=" + (if (img) "sw_images/eventi/" else "sw_files/eventi/")
                    var nome = nomeFile.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
                    if (nome.isBlank()) nome = if (img) "foto.jpg" else "allegato.pdf"
                    val dati = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    if (dati.size > 12 * 1024 * 1024) { cmsRis(tag, false, "File troppo grande (massimo 12 MB)"); return@Thread }
                    val conf = "----OpereBoundary" + System.currentTimeMillis()
                    val out = java.io.ByteArrayOutputStream()
                    fun testo(n: String, v: String) {
                        out.write(("--" + conf + "\r\nContent-Disposition: form-data; name=\"" + n + "\"\r\n\r\n").toByteArray(Charsets.UTF_8))
                        out.write(v.toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
                    }
                    if (img) { testo("idElemento_filesImage", id); testo("typeImage", "eventi") }
                    else { testo("nome_files", titolo); testo("linguaFile", "it"); testo("idElemento_files", id); testo("type", "eventi"); testo("tipoUpload", "2") }
                    out.write(("--" + conf + "\r\nContent-Disposition: form-data; name=\"" + (if (img) "filesImage[]" else "files[]") + "\"; filename=\"" + nome + "\"\r\nContent-Type: " + (if (img) "image/jpeg" else "application/pdf") + "\r\n\r\n").toByteArray(Charsets.UTF_8))
                    out.write(dati); out.write("\r\n".toByteArray())
                    out.write(("--" + conf + "--\r\n").toByteArray())
                    val c = URL(CMS + rel).openConnection() as HttpURLConnection
                    c.connectTimeout = 20000; c.readTimeout = 90000; c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Opere")
                    c.setRequestProperty("Cookie", cmsCookie.entries.joinToString("; ") { it.key + "=" + it.value })
                    c.requestMethod = "POST"; c.doOutput = true
                    c.setFixedLengthStreamingMode(out.size())
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + conf)
                    c.outputStream.use { it.write(out.toByteArray()) }
                    val codice = c.responseCode
                    val corpo = if (codice < 400) c.inputStream.bufferedReader().readText() else ""
                    c.disconnect()
                    cmsRis(tag, codice < 400, if (codice < 400) corpo else "Il sito ha risposto con errore " + codice)
                } catch (e: Exception) { cmsRis(tag, false, "Non riesco a caricare il file (" + (e.message ?: e.javaClass.simpleName) + ")") }
            }.start()
        }

        // Chiamate del modulo eventi per immagini e allegati (solo indirizzi consentiti)
        @JavascriptInterface
        fun cmsAjax(tag: String, rel: String, coppieJson: String) {
            Thread {
                try {
                    if (!Regex("^moduli/036eventi/ajax/(resize_and_crop|_getImages|_getFiles|_deleteFiles|_deleteImages)\\.php$").matches(rel)) { cmsRis(tag, false, "Indirizzo non valido"); return@Thread }
                    val arr = org.json.JSONArray(coppieJson)
                    val corpo = (0 until arr.length()).joinToString("&") { val kv = arr.getJSONArray(it); java.net.URLEncoder.encode(kv.getString(0), "UTF-8") + "=" + java.net.URLEncoder.encode(kv.getString(1), "UTF-8") }
                    val (c, p) = cmsRichiesta(CMS + rel, corpo)
                    cmsRis(tag, c < 400, if (c < 400) p else "Il sito ha risposto con errore " + c)
                } catch (e: Exception) { cmsRis(tag, false, "Non riesco a collegarmi al sito") }
            }.start()
        }

        // Nome utente ricordato su questo telefono ("" se non c'è)
        @JavascriptInterface
        fun cmsSalvato(): String = getSharedPreferences("cms", MODE_PRIVATE).getString("utente", "") ?: ""

        // Come cmsLogin, ma con la scelta di ricordare l'accesso (cifrato nel Keystore di Android)
        @JavascriptInterface
        fun cmsLoginR(utente: String, password: String, ricorda: Boolean) {
            Thread {
                var ok = false
                var msg = ""
                try {
                    ok = cmsAccedi(utente, password)
                    if (!ok) msg = "Utente o password non corretti"
                    else if (ricorda) {
                        if (cmsBloccoOk()) cmsMemorizza(utente, password)
                        else { msg = "Accesso riuscito, ma per ricordarlo serve un blocco schermo (PIN, impronta o sequenza)" }
                    }
                } catch (e: Exception) {
                    msg = "Non riesco a collegarmi al sito (" + (e.message ?: e.javaClass.simpleName) + ")"
                }
                cmsEsito(ok, msg)
            }.start()
        }

        // Chiede impronta o PIN del telefono e poi entra con l'accesso ricordato
        @JavascriptInterface
        fun cmsEntraSalvato() {
            runOnUiThread {
                val sp = getSharedPreferences("cms", MODE_PRIVATE)
                if (sp.getString("blob", null) == null) { cmsEsito(false, "Nessun accesso ricordato"); return@runOnUiThread }
                try { cmsChiediSblocco({
                    Thread {
                        var ok = false
                        var msg = ""
                        try {
                            val (u, w) = cmsLeggi()
                            ok = cmsAccedi(u, w)
                            if (!ok) { cmsDimentica(); msg = "Utente o password non valgono più: accedi di nuovo" }
                        } catch (e: Exception) {
                            msg = "Non riesco a entrare (" + (e.message ?: e.javaClass.simpleName) + ")"
                        }
                        cmsEsito(ok, msg)
                    }.start()
                }, { m -> cmsEsito(false, m) })
                } catch (e: Throwable) {
                    cmsEsito(false, "Non riesco a chiedere impronta o PIN (" + (e.message ?: e.javaClass.simpleName) + "): accedi con utente e password")
                }
            }
        }

        // Elimina un evento (solo se l'app ha già chiesto conferma) e rilegge l'elenco
        @JavascriptInterface
        fun cmsElimina(id: String) {
            Thread {
                try {
                    if (!Regex("^[0-9]{1,9}$").matches(id)) { cmsRis("elimina", false, "Numero evento non valido"); return@Thread }
                    val (c, _) = cmsRichiesta(CMS + "desk.php?m=36&mi=11&act=del&id=" + id, null)
                    if (c >= 400) { cmsRis("elimina", false, "Il sito ha risposto con errore " + c); return@Thread }
                    cmsLista("elimina")
                } catch (e: Exception) {
                    cmsRis("elimina", false, "Non riesco a collegarmi al sito")
                }
            }.start()
        }
    }

    // Cookie di sessione del sito, solo in memoria
    private val cmsCookie = LinkedHashMap<String, String>()
    private val CMS = "https://www.fcim.it/cms/"

    private fun cmsRelOk(rel: String): Boolean =
        Regex("^desk\\.php\\?m=36&mi=(11|12|13)(&idNews=[0-9]{1,9})?$").matches(rel)

    private fun cmsRis(tipo: String, ok: Boolean, dati: String) {
        val js = "window.cmsRis&&window.cmsRis(" + org.json.JSONObject.quote(tipo) + "," + ok + "," + org.json.JSONObject.quote(dati) + ")"
        runOnUiThread { web.evaluateJavascript(js, null) }
    }

    private fun cmsLista(tipo: String) {
        try {
            val (c, p) = cmsRichiesta(CMS + "desk.php?m=36&mi=11", null)
            val ok = c == 200 && p.contains("logout.php") && !p.contains("type=\"password\"")
            cmsRis(tipo, ok, if (ok) p else "Sessione scaduta: esci e rientra")
        } catch (e: Exception) {
            cmsRis(tipo, false, "Non riesco a collegarmi al sito")
        }
    }

    // ---- Accesso ricordato: cifrato con una chiave del Keystore, letto solo dopo impronta/PIN ----
    private fun cmsBloccoOk(): Boolean {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        return km != null && km.isDeviceSecure
    }

    private fun cmsChiave(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("opere_cms", null) as? javax.crypto.SecretKey)?.let { return it }
        val g = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(android.security.keystore.KeyGenParameterSpec.Builder("opere_cms",
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return g.generateKey()
    }

    private fun cmsMemorizza(utente: String, password: String) {
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, cmsChiave())
        val dati = org.json.JSONObject().put("u", utente).put("w", password).toString().toByteArray(Charsets.UTF_8)
        val ct = c.doFinal(dati)
        val b = { x: ByteArray -> android.util.Base64.encodeToString(x, android.util.Base64.NO_WRAP) }
        getSharedPreferences("cms", MODE_PRIVATE).edit().putString("blob", b(c.iv) + ":" + b(ct)).putString("utente", utente).apply()
    }

    private fun cmsLeggi(): Pair<String, String> {
        val s = getSharedPreferences("cms", MODE_PRIVATE).getString("blob", null) ?: throw Exception("nessun accesso salvato")
        val p = s.split(":")
        val iv = android.util.Base64.decode(p[0], android.util.Base64.NO_WRAP)
        val ct = android.util.Base64.decode(p[1], android.util.Base64.NO_WRAP)
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, cmsChiave(), javax.crypto.spec.GCMParameterSpec(128, iv))
        val j = org.json.JSONObject(String(c.doFinal(ct), Charsets.UTF_8))
        return Pair(j.getString("u"), j.getString("w"))
    }

    private fun cmsDimentica() {
        getSharedPreferences("cms", MODE_PRIVATE).edit().clear().apply()
        try { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("opere_cms") } catch (e: Exception) {}
    }

    // Schermata di Android per impronta o PIN; chiama ok() solo se confermata
    private fun cmsChiediSblocco(ok: () -> Unit, ko: (String) -> Unit) {
        if (!cmsBloccoOk()) { ko("Sul telefono non c’è un blocco schermo: l’accesso ricordato non si può usare"); return }
        val b = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle("Accesso al CMS")
            .setSubtitle("Conferma con impronta o PIN del telefono")
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else if (android.os.Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        } else {
            b.setNegativeButton("Annulla", mainExecutor) { _, _ -> ko("Accesso annullato") }
        }
        b.build().authenticate(android.os.CancellationSignal(), mainExecutor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { ok() }
                override fun onAuthenticationError(code: Int, msg: CharSequence?) { ko("Accesso annullato") }
            })
    }

    private fun cmsEsito(ok: Boolean, msg: String) {
        val js = "window.cmsEsito&&window.cmsEsito(" + ok + "," + org.json.JSONObject.quote(msg) + ")"
        runOnUiThread { web.evaluateJavascript(js, null) }
    }

    // Una richiesta al CMS con i cookie di sessione; non segue da sola i reindirizzamenti
    private fun cmsRichiesta(url: String, corpo: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Opere")
        if (cmsCookie.isNotEmpty()) c.setRequestProperty("Cookie", cmsCookie.entries.joinToString("; ") { it.key + "=" + it.value })
        if (corpo != null) {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
        }
        try {
            val codice = c.responseCode
            c.headerFields["Set-Cookie"]?.forEach { r ->
                val kv = r.substringBefore(";")
                val k = kv.substringBefore("=")
                val v = kv.substringAfter("=", "")
                if (k.isNotBlank()) cmsCookie[k.trim()] = v
            }
            val loc = c.getHeaderField("Location") ?: ""
            val testo = if (codice in 300..399) loc else (if (codice < 400) c.inputStream.bufferedReader().readText() else "")
            return Pair(codice, testo)
        } finally { c.disconnect() }
    }

    private fun cmsAccedi(utente: String, password: String): Boolean {
        cmsCookie.clear()
        cmsRichiesta(CMS + "area_gestione_cms.php", null)
        val corpo = "email=" + java.net.URLEncoder.encode(utente, "UTF-8") +
            "&password=" + java.net.URLEncoder.encode(password, "UTF-8") + "&invia="
        cmsRichiesta(CMS + "area_gestione_cms.php", corpo)
        // Controllo: dentro, la pagina degli eventi ha "Esci" e non ha il modulo con la password
        val (codice, pagina) = cmsRichiesta(CMS + "desk.php?m=36&mi=11", null)
        return codice == 200 && pagina.contains("logout.php") && !pagina.contains("type=\"password\"")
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
