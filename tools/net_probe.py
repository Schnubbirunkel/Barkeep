import sys, urllib.request, urllib.error
u = "https://upload.wikimedia.org/wikipedia/commons/thumb/2/21/W2407-JackDaniels_No7_5_4264.JPG/500px-W2407-JackDaniels_No7_5_4264.JPG?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail"
out = []
for ua in ["okhttp/4.12.0", "Barkeep/1.17.1 (https://github.com/Schnubbirunkel/Barkeep; Android app)", "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36"]:
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": ua}), timeout=20); out.append(f"{r.status} {len(r.read())} bytes | {ua}")
    except urllib.error.HTTPError as e: out.append(f"{e.code} | {ua} | {e.read()[:200]!r}")
open(sys.argv[1], "w").write("\n".join(out)); print("\n".join(out))
