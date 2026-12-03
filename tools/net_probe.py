import json, sys, urllib.parse, urllib.request, urllib.error
def enc(s): return urllib.parse.quote(s, safe="-_.~")
UAS = ["Barkeep-Android - https://github.com/Schnubbirunkel/Barkeep", "Barkeep/1.17 (https://github.com/Schnubbirunkel/Barkeep; barkeep@users.noreply.github.com)", "Dalvik/2.1.0 (Linux; U; Android 15; Pixel 8)"]
kind = "(whisky OR whiskey OR liquor)"
urls = []
for q in ["Jack Daniel's", "Jack Daniel's Old No. 7", "Aperol"]:
    s = " ".join([q, kind, "bottle", "filetype:bitmap"])
    urls.append("https://commons.wikimedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrnamespace=6&gsrlimit=24&prop=imageinfo&iiprop=url&iiurlwidth=500&gsrsearch=" + enc(s))
urls.append("https://world.openfoodfacts.org/api/v2/search?brands_tags=jack-daniel-s&categories_tags=en:alcoholic-beverages&fields=product_name,brands,image_front_url,image_front_small_url&page_size=24&sort_by=unique_scans_n")
out = []
for ua in UAS:
    for u in urls:
        try:
            r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": ua}), timeout=20); code = r.status; body = r.read()[:300]
        except urllib.error.HTTPError as e: code = e.code; body = e.read()[:300]
        except Exception as e: code = "EXC"; body = str(e).encode()
        out.append(f"{code} | {ua[:30]} | {u[:110]}\n    {body!r}")
open(sys.argv[1], "w").write("\n".join(out)); print("\n".join(out))
