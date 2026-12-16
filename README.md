# Opere FCIM

Avvisi, eventi e preghiere per ogni opera della Famiglia del Cuore Immacolato di Maria, con il libretto "Francesco e Giacinta, pregate con me".

Versione: **Mk 19** (emblemi anche nei cerchi degli avvisi e dei testi dai siti, emblema generale in alto al posto della F e emblema dell'opera nella casella verde; Mk 18 emblemi senza scritta nelle tessere — Fatima esclusa: la scritta è dentro il cuore del logo; Mk 17 emblema generale al posto della G, Mk 16 loghi, Mk 15 testi dai siti, Mk 13 grafica app). I loghi sono in `docs/loghi.js` come immagini incorporate, così funzionano anche senza rete.

- `docs/` l'app (pagina web), pubblicata con GitHub Pages: si aggiorna senza reinstallare. Su iPhone si usa da Safari con "Aggiungi alla schermata Home".
- `app/` guscio Android (WebView) che apre la pagina di `docs/`. Si ricompila solo se cambia il codice nativo.
- `backend/Code.gs` script Google Apps Script con il foglio comune dei dati.

## Messa in funzione

1. **Pages**: Impostazioni > Pages > Branch `main`, cartella `/docs`. Indirizzo: https://paleletribu.github.io/FCIM/
2. **Foglio**: nuovo Foglio Google > Estensioni > Apps Script > incolla `backend/Code.gs`, cambia `PIN_CREATORE`, Distribuisci > Applicazione web (Esegui come: me, Accesso: Chiunque). Copia l'URL `/exec` nella riga `API_URL` di `docs/index.html`.
3. **APK**: Impostazioni > Secrets > Actions > `CHIAVE_FIRMA` = chiave `.jks` in base64 (la stessa di MyWatch: alias e password `mywatch`; per una nuova: `keytool -genkeypair -keystore chiave.jks -alias mywatch -storepass mywatch -keypass mywatch -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=Opere"` poi `base64 -w0 chiave.jks`). Poi Actions > APK > Run workflow. L'APK esce nelle Release come `Opere.apk`.

Nel deposito non va nessun dato e nessuna chiave. In modalità prova (senza `API_URL`) i dati restano sul telefono: PIN creatore 0000, responsabili 1111 e seguenti.
