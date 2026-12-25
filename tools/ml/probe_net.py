import urllib.request, json
urls = [
 "https://upload.wikimedia.org/wikipedia/commons/c/c8/Example.ogg",
 "https://commons.wikimedia.org/w/api.php?action=query&format=json&list=search&srsearch=filetype%3Aaudio%20piano&srnamespace=6&srlimit=8",
]
for u in urls:
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent":"ai2sheet/1.0"}), timeout=25)
        b = r.read()
        print("OK", r.status, len(b), u[:80])
        if b.startswith(b"{"):
            d = json.loads(b)
            for it in d.get("query",{}).get("search",[]):
                print("   ", it["title"])
    except Exception as e:
        print("FAIL", type(e).__name__, u[:80])
