#!/usr/bin/env python3
"""Legge i siti dell'FCIM e delle opere e scrive docs/feed.json (avvisi ed eventi)."""
import json, re, sys, html, datetime, urllib.request, urllib.parse
SITI = {
 "fcim": "https://fcim.it", "birgi": "https://www.operabirgi.it", "montignoso": "https://www.operamontignoso.it",
 "villatroili": "https://www.operavillatroili.it", "ostuni": "https://operaostuni.it", "forli": "https://www.operaforli.it",
 "fatima": "https://www.operafatima.pt", "aracaju": "https://www.operaaracaju.com.br"}
MESI = {m: i+1 for i, m in enumerate("gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre".split())}
MESI.update({m: i+1 for i, m in enumerate("janeiro fevereiro março abril maio junho julho agosto setembro outubro novembro dezembro".split())})
MESI.update({"marco": 3})
RE_DATA = re.compile(r"\b(\d{1,2})\s*(?:º|°)?\s+(?:de\s+)?(" + "|".join(MESI) + r")\s+(?:de\s+)?(\d{4})\b", re.I)
MAX_PER_SITO, MAX_PAGINE = 10, 5
UA = {"User-Agent": "Mozilla/5.0 (compatibile; OpereFCIM-feed)"}

def get(url):
    try:
        req = urllib.request.Request(url, headers=UA)
        with urllib.request.urlopen(req, timeout=25) as r:
            raw = r.read()
            m = re.search(rb"charset=([\w-]+)", r.headers.get("Content-Type", "").encode() + raw[:2000])
            return raw.decode(m.group(1).decode() if m else "utf-8", "replace")
    except Exception as e:
        print("ERR", url, e, file=sys.stderr); return ""

def testo(h):
    h = re.sub(r"(?is)<(script|style|nav|footer|header)\b.*?</\1>", " ", h)
    h = re.sub(r"(?i)<br\s*/?>|</p>|</div>|</li>|</h\d>", "\n", h)
    h = html.unescape(re.sub(r"<[^>]+>", " ", h))
    return re.sub(r"[ \t\r\f\v\xa0]+", " ", re.sub(r"\n\s*\n+", "\n", h)).strip()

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

def links(base, h):
    host = urllib.parse.urlparse(base).netloc.replace("www.", "")
    r = []
    for href in re.findall(r'href=["\']([^"\'#]+)["\']', h, re.I):
        u = urllib.parse.urljoin(base + "/", html.unescape(href)).split("?")[0]
        p = urllib.parse.urlparse(u)
        if p.netloc.replace("www.", "") != host: continue
        r.append(u)
    return r

def main():
    oggi = datetime.date.today().isoformat(); tutti = []
    for sid, base in SITI.items():
        home = get(base + "/")
        if not home: continue
        L = links(base, home)
        # pagine elenco: percorsi a un solo segmento (eventi, news, attivita…)
        elenchi = []
        for u in L:
            p = urllib.parse.urlparse(u).path.strip("/")
            if p and "/" not in p and not re.search(r"-\d+$", p) and re.search(r"event|attiv|news|avvis|sussid|giovani|comunic|noticia|atividad", p, re.I) and u not in elenchi:
                elenchi.append(u)
        pagine = [home] + [get(u) for u in elenchi[:MAX_PAGINE]]
        voci = {}
        for pg in pagine:
            for u in links(base, pg):
                m = re.match(r"https?://[^/]+/([a-z0-9-]+)/([a-z0-9_.-]*?-(\d{2,6}))$", u, re.I)
                if m: voci[u] = (m.group(1).lower(), int(m.group(3)))
        ordine = sorted(voci.items(), key=lambda kv: -kv[1][1])
        eventi = [x for x in ordine if "event" in x[1][0]]
        altri = [x for x in ordine if "event" not in x[1][0]]
        scelti = eventi[:MAX_PER_SITO] + altri[:MAX_PER_SITO]
        for u, (sez, n) in scelti:
            d = get(u)
            if not d: continue
            tit = meta(d, "og:title") or (re.search(r"(?is)<h1[^>]*>(.*?)</h1>", d) and testo(re.search(r"(?is)<h1[^>]*>(.*?)</h1>", d).group(1))) or ""
            if not tit:
                mt = re.search(r"(?is)<title>(.*?)</title>", d); tit = testo(mt.group(1)) if mt else ""
            tit = re.sub(r"\s*[|\-–]\s*(Opera|FCIM|Famiglia).*$", "", tit).strip()
            if not tit: continue
            corpo = testo(re.search(r"(?is)<body.*", d).group(0)) if re.search(r"(?is)<body", d) else testo(d)
            desc = meta(d, "og:description") or meta(d, "description")
            img = meta(d, "og:image")
            if img: img = urllib.parse.urljoin(u, img)
            kind = "eventi" if "event" in sez else "avvisi"
            date = date_list(corpo) if kind == "eventi" else []
            luogo = ""
            ml = re.search(r"(?im)^\s*(?:Luogo|Dove|Local|Onde)\s*:\s*(.+)$", corpo)
            if ml: luogo = ml.group(1).strip()[:120]
            mo = re.search(r"(?im)^\s*(?:Ore|Orario|Hora|Horário)\s*:?\s*(.+)$", corpo)
            tutti.append({"site": sid, "kind": kind, "id": n, "titolo": tit[:160], "url": u, "img": img,
                          "testo": (desc or "")[:300], "date": date, "luogo": luogo, "ora": (mo.group(1).strip()[:40] if mo else "")})
    # eventi con tutte le date passate: scartati
    out = [i for i in tutti if not (i["kind"] == "eventi" and i["date"] and max(i["date"]) < oggi)]
    json.dump({"aggiornato": datetime.datetime.utcnow().isoformat(timespec="minutes") + "Z", "items": out},
              open("docs/feed.json", "w"), ensure_ascii=False, indent=0)
    print(len(out), "voci")
main()
