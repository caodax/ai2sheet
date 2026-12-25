import urllib.request
urls = [
 "https://pypi.org/simple/imageio-ffmpeg/",
 "https://raw.githubusercontent.com/spotify/basic-pitch/main/README.md",
 "https://files.pythonhosted.org/",
 "https://archive.org/",
]
for u in urls:
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent":"ai2sheet/1.0"}), timeout=20)
        r.read(64)
        print("OK", r.status, u)
    except Exception as e:
        print("FAIL", type(e).__name__, u)
