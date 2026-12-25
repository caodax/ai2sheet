import urllib.request
for u in ["https://pypi.tuna.tsinghua.edu.cn/simple/tensorflow-cpu/",
          "https://mirrors.aliyun.com/pypi/simple/tensorflow-cpu/",
          "https://registry.npmmirror.com/"]:
    try:
        r=urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent":"pip/24"}), timeout=20)
        b=r.read(200)
        print("OK", r.status, len(b), u)
    except Exception as e:
        print("FAIL", type(e).__name__, u)
