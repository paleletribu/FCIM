import urllib.request,re,os,sys
os.makedirs("debug",exist_ok=True)
for n,u in enumerate(open("tools/debug_urls.txt").read().split()):
    try:
        h=urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":"Mozilla/5.0"}),timeout=25).read().decode("utf-8","replace")
        h=re.sub(r"(?is)<(script|style|svg)\b.*?</\1>","",h)
        open("debug/%02d.html"%n,"w").write("<!-- %s -->\n%s"%(u,h))
    except Exception as e: print(u,e)
