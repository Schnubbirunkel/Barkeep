#!/usr/bin/env python3
"""Compares candidate picture sources for the manual bottle picture search (runs in GitHub Actions)."""
import json, sys, time, urllib.parse, urllib.request

UA = {"User-Agent": "Barkeep/1.16 (github.com/Schnubbirunkel/Barkeep)"}
Q = ["Jack", "Jack Daniel's", "Aperol", "Monkey 47", "Hendrick's", "Bacardi Carta Blanca", "Baileys", "Jägermeister", "Fireball", "Lillet Blanc", "Havana Club 7"]
out = []


def get(url):
    t = time.time()
    try:
        r = json.loads(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=20).read())
        return r, time.time() - t, None
    except Exception as e:
        return None, time.time() - t, str(e)[:120]


def commons(q):
    u = "https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode({"action": "query", "format": "json", "generator": "search", "gsrnamespace": 6,
        "gsrsearch": q + " bottle filetype:bitmap", "gsrlimit": 10, "prop": "imageinfo", "iiprop": "url", "iiurlwidth": 300})
    r, dt, err = get(u)
    pages = sorted((r or {}).get("query", {}).get("pages", {}).values(), key=lambda p: p.get("index", 0))
    return [p["title"] for p in pages], dt, err


def wikidata(q):
    r, dt, err = get("https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode({"action": "wbsearchentities", "search": q, "language": "en", "type": "item", "limit": 7, "format": "json"}))
    ids = [e["id"] for e in (r or {}).get("search", [])]
    labels = {e["id"]: e.get("label", "") + " – " + e.get("description", "") for e in (r or {}).get("search", [])}
    res = []
    if ids:
        e2, dt2, _ = get("https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode({"action": "wbgetentities", "ids": "|".join(ids), "props": "claims", "format": "json"}))
        dt += dt2
        for i in ids:
            c = (e2 or {}).get("entities", {}).get(i, {}).get("claims", {})
            img = [x["mainsnak"].get("datavalue", {}).get("value") for k in ("P18", "P154") for x in c.get(k, [])]
            if img: res.append(labels[i] + " => " + ", ".join(map(str, img[:2])))
    return res, dt, err


def wikipedia(q):
    r, dt, err = get("https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode({"action": "query", "format": "json", "generator": "search", "gsrsearch": q + " liquor",
        "gsrlimit": 6, "prop": "pageimages", "piprop": "thumbnail", "pithumbsize": 300}))
    pages = sorted((r or {}).get("query", {}).get("pages", {}).values(), key=lambda p: p.get("index", 0))
    return [p["title"] + (" => " + p["thumbnail"]["source"] if "thumbnail" in p else " (no image)") for p in pages], dt, err


def upcitemdb(q):
    r, dt, err = get("https://api.upcitemdb.com/prod/trial/search?" + urllib.parse.urlencode({"s": q, "match_mode": 0, "type": "product"}))
    return [i.get("title", "") + " | " + i.get("category", "") + " | imgs=" + str(len(i.get("images") or [])) for i in (r or {}).get("items", [])[:8]], dt, err


def offsearch(q):
    r, dt, err = get("https://search.openfoodfacts.org/search?" + urllib.parse.urlencode({"q": q + ' categories_tags:"en:alcoholic-beverages"', "page_size": 8,
        "fields": "product_name,brands,image_front_small_url"}))
    return [(h.get("brands") or "") + " / " + str(h.get("product_name")) + (" [img]" if h.get("image_front_small_url") else "") for h in (r or {}).get("hits", [])], dt, err


for name, fn in [("COMMONS", commons), ("WIKIDATA", wikidata), ("WIKIPEDIA", wikipedia), ("UPCITEMDB", upcitemdb), ("OFF-SEARCH (alcoholic only)", offsearch)]:
    out.append("=" * 20 + " " + name)
    for q in Q:
        res, dt, err = fn(q)
        out.append(f"--- {q}  ({dt:.1f}s){'  ERROR ' + err if err else ''}")
        out += ["   " + x for x in res[:8]]
        time.sleep(1.2 if name.startswith("UPC") else 0.3)
open(sys.argv[1], "w").write("\n".join(out))
print("\n".join(out))
