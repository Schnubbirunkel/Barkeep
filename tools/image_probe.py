#!/usr/bin/env python3
"""Compares picture sources for the manual bottle picture search (runs in GitHub Actions)."""
import json, re, sys, time, urllib.parse, urllib.request

UA = {"User-Agent": "Barkeep/1.16 (https://github.com/Schnubbirunkel/Barkeep; android app)"}
# what the app knows: typed text + the ingredient the bottle counts as
Q = [("Jack", "whiskey"), ("Jack Daniel's", "whiskey"), ("Fireball", "whisky"), ("Monkey 47", "gin"), ("Lillet Blanc", "aperitif"),
     ("Havana Club 7", "rum"), ("Bacardi Carta Blanca", "rum"), ("Absolut", "vodka"), ("Malibu", "rum"), ("Tanqueray", "gin"),
     ("Cointreau", "liqueur"), ("Aperol", "aperitif"), ("Sierra Silver", "tequila"), ("Bombay Sapphire", "gin")]
out = []


def get(url):
    for t in range(3):
        try:
            s = time.time()
            r = json.loads(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=20).read())
            return r, time.time() - s, None
        except Exception as e:
            err = str(e)[:80]
            if "429" in err: time.sleep(4 + 4 * t); continue
            return None, 0, err
    return None, 0, err


def words(s): return [w for w in re.sub(r"[^a-z0-9 ]", " ", s.lower().replace("'", "")).split() if len(w) > 1]


def commons(q, kind):
    u = "https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode({"action": "query", "format": "json", "generator": "search", "gsrnamespace": 6,
        "gsrsearch": f"{q} {kind} bottle filetype:bitmap", "gsrlimit": 20, "prop": "imageinfo", "iiprop": "url|size", "iiurlwidth": 300})
    r, dt, err = get(u)
    pages = sorted((r or {}).get("query", {}).get("pages", {}).values(), key=lambda p: p.get("index", 0))
    need = words(q)
    keep = [p["title"] for p in pages if all(w in " ".join(words(p["title"])) for w in need)]
    return keep, dt, err


def off(q, kind):
    # v2 search: brand tag + alcoholic category, only products with a front picture
    brand = re.sub(r"[^a-z0-9]+", "-", q.lower().replace("'", "")).strip("-")
    u = "https://world.openfoodfacts.org/api/v2/search?" + urllib.parse.urlencode({"brands_tags": brand, "categories_tags": "en:alcoholic-beverages",
        "fields": "product_name,brands,image_front_small_url", "page_size": 10, "sort_by": "unique_scans_n"})
    r, dt, err = get(u)
    return [(p.get("brands") or "") + " / " + str(p.get("product_name")) for p in (r or {}).get("products", []) if p.get("image_front_small_url")], dt, err


def offtext(q, kind):
    u = "https://world.openfoodfacts.org/api/v2/search?" + urllib.parse.urlencode({"categories_tags": "en:alcoholic-beverages", "search_terms": q,
        "fields": "product_name,brands,image_front_small_url", "page_size": 10})
    r, dt, err = get(u)
    return [(p.get("brands") or "") + " / " + str(p.get("product_name")) for p in (r or {}).get("products", []) if p.get("image_front_small_url")], dt, err


for name, fn in [("COMMONS (query + kind + bottle, title must contain the query words)", commons), ("OFF v2 brand tag + alcoholic", off)]:
    out.append("=" * 20 + " " + name)
    for q, k in Q:
        res, dt, err = fn(q, k)
        out.append(f"--- {q} [{k}]  ({dt:.1f}s) {len(res)} hits{'  ERROR ' + err if err else ''}")
        out += ["   " + x for x in res[:6]]
        time.sleep(1.5)
open(sys.argv[1], "w").write("\n".join(out))
print("\n".join(out))
