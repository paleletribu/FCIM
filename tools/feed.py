#!/usr/bin/env python3
"""Legge i siti dell'FCIM e delle opere e scrive docs/feed.json (avvisi ed eventi, con testo completo).
Le voci tolte dal sito (pagina 404 o vuota) spariscono dal feed; quelle ancora online restano (max 30 per sito e tipo)."""
import json, re, sys, html, datetime, os, urllib.request, urllib.parse, urllib.error
from concurrent.futures import ThreadPoolExecutor
SITI = {
 "fcim": "https://fcim.it", "birgi": "https://www.operabirgi.it", "montignoso": "https://www.operamontignoso.it",
 "villatroili": "https://www.operavillatroili.it", "ostuni": "https://operaostuni.it", "forli": "https://www.operaforli.it",
 "fatima": "https://www.operafatima.pt", "aracaju": "https://www.operaaracaju.com.br"}
MESI = {m: i+1 for i, m in enumerate("gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre".split())}
MESI.update({m: i+1 for i, m in enumerate("janeiro fevereiro março abril maio junho julho agosto setembro outubro novembro dezembro".split())})
MESI.update({"marco": 3})
RE_DATA = re.compile(r"\b(\d{1,2})\s*(?:º|°)?\s+(?:de\s+)?(" + "|".join(MESI) + r")\s+(?:de\s+)?(\d{4})\b", re.I)
RE_SENZA_ANNO = re.compile(r"\b(\d{1,2})(?:\s*[-–/]\s*(\d{1,2}))?\s+(?:de\s+)?(" + "|".join(MESI) + r")\b(?!\s+(?:de\s+)?\d{4})", re.I)
RE_NUM = re.compile(r"\b(\d{1,2})/(\d{1,2})/(\d{4})\b")
MAX_PER_SITO, MAX_PAGINE, MAX_TENUTE = 10, 5, 30
UA = {"User-Agent": "Mozilla/5.0 (compatibile; OpereFCIM-feed)"}
FEED = "docs/feed.json"

def get(url):
    """(stato, testo): stato 'ok', 'gone' (404/410) o 'err' (errore temporaneo)."""
    try:
        req = urllib.request.Request(url, headers=UA)
        with urllib.request.urlopen(req, timeout=25) as r:
            raw = r.read()
            m = re.search(rb"charset=([\w-]+)", r.headers.get("Content-Type", "").encode() + raw[:2000])
            return "ok", raw.decode(m.group(1).decode() if m else "utf-8", "replace")
    except urllib.error.HTTPError as e:
        print("ERR", url, e, file=sys.stderr); return ("gone" if e.code in (404, 410) else "err"), ""
    except Exception as e:
        print("ERR", url, e, file=sys.stderr); return "err", ""

def righe(h):
    h = re.sub(r"(?is)<(script|style)\b.*?</\1>", " ", h)
    h = re.sub(r"(?i)<br\s*/?>|</p>|</div>|</li>|</h\d>|</tr>", "\n", h)
    h = html.unescape(re.sub(r"<[^>]+>", " ", h)).replace("\r", "")
    out = []
    for r in h.split("\n"):
        r = re.sub(r"[ \t\xa0​]+", " ", r).strip()
        if r: out.append(r)
    return out

def testo(h): return " ".join(righe(h))

def meta(h, p):
    for tag in re.findall(r"<meta\b[^>]*>", h, re.I):
        if re.search(r'(?:property|name)\s*=\s*["\']%s["\']' % p, tag, re.I):
            m = re.search(r'content\s*=\s*(["\'])(.*?)\1', tag, re.I | re.S)
            if m: return html.unescape(m.group(2)).strip()
    return ""

def date_list(t):
    out = set()
    for g, m, a in RE_DATA.findall(t):
        try: out.add(datetime.date(int(a), MESI[m.lower()], int(g)).isoformat())
        except Exception: pass
    return sorted(out)

def date_senza_anno(t, pub):
    """Date come '27-30 Dezembro' (senza anno): anno della pubblicazione, o dell'anno in corso."""
    out = set(); oggi = datetime.date.today()
    anno = int(pub[:4]) if pub else oggi.year; mp = int(pub[5:7]) if pub else oggi.month
    for a, b, m in RE_SENZA_ANNO.findall(t):
        mese = MESI[m.lower()]; y = anno + (1 if mese < mp - 6 else 0)
        for g in (a, b):
            if g:
                try: out.add(datetime.date(y, mese, int(g)).isoformat())
                except Exception: pass
    return sorted(out)

def num_date(t):
    m = RE_NUM.search(t)
    if not m: return ""
    try: return datetime.date(int(m.group(3)), int(m.group(2)), int(m.group(1))).isoformat()
    except Exception: return ""

def links(base, h, anyhost=False):
    host = urllib.parse.urlparse(base).netloc.replace("www.", "")
    hosts = {urllib.parse.urlparse(b).netloc.replace("www.", "") for b in SITI.values()}
    r = []
    for href in re.findall(r'href=["\']([^"\'#]+)["\']', h, re.I):
        u = urllib.parse.urljoin(base + "/", html.unescape(href)).split("?")[0]
        n = urllib.parse.urlparse(u).netloc.replace("www.", "")
        if n != host and not (anyhost and n in hosts): continue
        r.append(u)
    return r

def parse(d, u):
    """Estrae titolo, sottotitolo, data di pubblicazione e testo completo dalla pagina di una voce."""
    i = d.find("<h1")
    if i < 0: return None
    fine = [p for p in (d.find(k, i) for k in ("social_share", "share-social", '<div class="col-md-4')) if p > 0]
    seg = d[i: min(fine) if fine else len(d)]
    mt = re.search(r"(?is)<h1[^>]*>(.*?)</h1>", seg)
    tit = testo(mt.group(1)) if mt else ""
    seg = seg[mt.end():] if mt else seg
    sub = ""
    ms = re.search(r'(?is)<p[^>]*class="[^"]*par1[^"]*"[^>]*>(.*?)</p>', seg)
    if ms: sub = testo(ms.group(1)); seg = seg.replace(ms.group(0), "", 1)
    tempo = ""
    mm = re.search(r"(?is)<time[^>]*>(.*?)</time>", seg)
    if mm: tempo = testo(mm.group(1)); seg = seg.replace(mm.group(0), "", 1)
    seg = re.sub(r'(?is)<ul[^>]*class="[^"]*slider-img[^"]*".*?</ul>', "", seg)
    seg = re.sub(r"(?is)<(?:ul|div)[^>]*class=\"[^\"]*(?:slider|share)[^\"]*\".*?</(?:ul|div)>", "", seg)
    corpo = righe(seg)
    if not tit: return None
    return {"titolo": tit[:200], "sub": sub[:300], "tempo": tempo, "corpo": corpo}

def voce(sid, kind, gen, u, d, prev=None):
    p = parse(d, u)
    if not p: return None
    corpo = "\n".join(p["corpo"])[:20000]
    tutto = p["titolo"] + "\n" + p["sub"] + "\n" + corpo
    pub = num_date(p["tempo"])
    plain = bool(p["tempo"]) and not re.search(r"(?i)\b(dal|del|de|desde)\b", p["tempo"])
    date = []
    if kind == "eventi":
        date = date_list(tutto)
        if not date: date = date_senza_anno(p["titolo"] + "\n" + p["sub"], pub)
        if not date and plain and pub: date = [pub]
    img = meta(d, "og:image")
    if img: img = urllib.parse.urljoin(u, img)
    mo = re.search(r"(?im)^\s*(?:Ore|Orario|Hora|Horário)\s*:?\s*(.+)$", tutto)
    ml = re.search(r"(?im)^\s*(?:Luogo|Dove|Local|Onde)\s*:\s*(.+)$", tutto)
    m = re.search(r"-(\d{2,6})$", u)
    return {"site": sid, "kind": kind, "id": int(m.group(1)) if m else 0, "titolo": p["titolo"], "sub": p["sub"],
            "url": u, "img": img, "testo": (p["sub"] or corpo.replace("\n", " "))[:220], "corpo": corpo,
            "pub": pub, "date": date,
            "luogo": ml.group(1).strip()[:120] if ml else "", "ora": mo.group(1).strip()[:40] if mo else ""}

def main():
    oggi = datetime.date.today().isoformat()
    prev = {}
    if os.path.exists(FEED):
        try: prev = {i["url"]: i for i in json.load(open(FEED))["items"]}
        except Exception: prev = {}
    cand = {}   # url -> (site, kind)
    siti_ok = set()
    for sid, base in SITI.items():
        st, home = get(base + "/")
        if not home: continue
        L = links(base, home, anyhost=(sid == "fcim"))
        if sid == "fcim":   # eventi generali: collegamenti della home verso /eventi/...-id
            for u in L:
                if re.match(r"https?://[^/]+/eventi/[a-z0-9_.-]*-\d{2,6}$", u, re.I): cand.setdefault(u, ("fcim", "eventi"))
            L = [u for u in L if urllib.parse.urlparse(u).netloc.replace("www.", "") == "fcim.it"]
        elenchi = []
        for u in L:
            p = urllib.parse.urlparse(u).path.strip("/")
            if p and "/" not in p and not re.search(r"-\d+$", p) and re.search(r"event|attiv|news|avvis|sussid|giovani|comunic|noticia|atividad", p, re.I) and u not in elenchi:
                elenchi.append(u)
        pagine = [home] + [get(u)[1] for u in elenchi[:MAX_PAGINE]]
        voci = {}
        for pg in pagine:
            for u in links(base, pg):
                m = re.match(r"https?://[^/]+/([a-z0-9-]+)/([a-z0-9_.-]*?-(\d{2,6}))$", u, re.I)
                if m: voci[u] = (m.group(1).lower(), int(m.group(3)))
        if not voci:
            print("SITO SENZA VOCI", sid, len(home), home[:150].replace("\n", " "), file=sys.stderr); continue
        siti_ok.add(sid)
        ordine = sorted(voci.items(), key=lambda kv: -kv[1][1])
        eventi = [x for x in ordine if "event" in x[1][0]]
        altri = [x for x in ordine if "event" not in x[1][0]]
        for u, (sez, n) in eventi[:MAX_PER_SITO] + altri[:MAX_PER_SITO]:
            cand.setdefault(u, (sid, "eventi" if "event" in sez else "avvisi"))
    for u, it in prev.items():           # le voci già note restano finché la pagina esiste
        cand.setdefault(u, (it["site"], it["kind"]))
    def lavora(u):
        sid, kind = cand[u]
        st, d = get(u)
        if st == "gone": return u, None
        if st == "err" or not d: return u, prev.get(u)
        v = voce(sid, kind, sid == "fcim", u, d)
        if v is None:
            print("PAGINA SENZA TITOLO", u, len(d), d[:120].replace("\n", " "), file=sys.stderr)
            return u, (None if sid in siti_ok else prev.get(u))   # tolta solo se il sito risponde bene
        return u, v
    with ThreadPoolExecutor(8) as ex: risultati = list(ex.map(lavora, list(cand)))
    out = [v for u, v in risultati if v]
    if len(prev) >= 10 and len(out) < len(prev) * 0.5:
        print("TROPPE VOCI PERSE: lascio il feed com'era", len(out), "<", len(prev), file=sys.stderr); return
    vecchio = (datetime.date.today() - datetime.timedelta(days=180)).isoformat()
    out = [i for i in out if not (i["kind"] == "eventi" and i["date"] and max(i["date"]) < oggi)
           and not (i["kind"] == "eventi" and not i["date"] and i.get("pub") and i["pub"] < vecchio)]
    # al massimo MAX_TENUTE per sito e tipo, le più recenti
    gruppi = {}
    for i in out: gruppi.setdefault((i["site"], i["kind"]), []).append(i)
    out = [i for g in gruppi.values() for i in sorted(g, key=lambda x: -x["id"])[:MAX_TENUTE]]
    out.sort(key=lambda i: (i["site"], i["kind"], -i["id"]))
    json.dump({"aggiornato": datetime.datetime.utcnow().isoformat(timespec="minutes") + "Z", "items": out},
              open(FEED, "w"), ensure_ascii=False, indent=0)
    print(len(out), "voci;", len(prev), "prima; siti ok:", sorted(siti_ok))
main()
