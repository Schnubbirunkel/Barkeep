#!/usr/bin/env python3
"""
Checks which ingredients of all recipe sources (built-in, TheCocktailDB, community collection)
are not known to Barkeep's catalog. Runs in GitHub Actions (the data is only read, never stored
in the repository) and writes a report: unresolved names sorted by how many recipes use them.

Mirrors data/Catalog.kt resolve() – keep both in sync.
"""
import ast, csv, io, json, re, sys, time, urllib.request
from collections import Counter

ROOT = __file__.rsplit("/tools/", 1)[0]
cat = json.load(open(ROOT + "/app/src/main/assets/ingredients.json"))


def norm(s): return re.sub(r"\s+", " ", s.strip().lower().replace("’", "'"))


def spelling(s):
    for a, b in [("whiskey", "whisky"), ("ä", "ae"), ("ö", "oe"), ("ü", "ue"), ("ß", "ss"), ("é", "e"), ("ç", "c"), ("ñ", "n"), ("à", "a"),
                 ("è", "e"), ("ê", "e"), ("ë", "e"), ("á", "a"), ("â", "a"), ("ã", "a"), ("í", "i"), ("î", "i"), ("ï", "i"), ("ó", "o"), ("ô", "o"),
                 ("õ", "o"), ("ú", "u"), ("û", "u")]:
        s = s.replace(a, b)
    return s


aliases = {}
for i in cat["ingredients"]:
    for n in (i["en"], i["de"], i["key"].replace("_", " ")):
        aliases[spelling(norm(n))] = i["key"]
for k, v in cat["aliases"].items():
    aliases[spelling(norm(k))] = v
by_suffix = sorted([(k, v) for k, v in aliases.items() if len(k) >= 3], key=lambda kv: -len(kv[0]))
noise = re.compile(r"\b(fresh(ly)?( squeezed)?|chilled|cold|homemade|home-made|premium|good quality|quality|organic|frischer?|frisch gepresst(er)?|selbstgemacht(er)?)\b")


cat_of = {i["key"]: i["category"] for i in cat["ingredients"]}
# Catalog.guessCategory – read the patterns straight from the Kotlin source so both stay identical
_kt = open(ROOT + "/app/src/main/java/de/schnubbirunkel/barkeep/data/Catalog.kt").read()
_block = _kt[_kt.index("private val guesses"):_kt.index(".map { (c, p) -> c to Regex(p) }")]
GUESSES = [(c, re.compile(json.loads('"' + p + '"').replace("(?! lemon)", "(?! lemon)"))) for c, p in re.findall(r'"(\w+)" to "((?:[^"\\]|\\.)*)"', _block)]
STRICT = {"liqueur", "syrup", "juice", "bitters"}


def guess(name):
    n = norm(name)
    for c, rx in GUESSES:
        if rx.search(n): return c
    return "other"


def fits(key, g): return g not in STRICT or cat_of.get(key) == g


def resolve_text(raw):
    n = spelling(norm(raw))
    if n in aliases: return aliases[n]
    c = re.sub(r"\s+", " ", re.sub(r"[^a-z0-9 &'.-]", " ", noise.sub(" ", re.sub(r"\(.*?\)", " ", n)))).strip()
    if c in aliases: return aliases[c]
    if c.endswith("s") and c[:-1] in aliases: return aliases[c[:-1]]
    if c.endswith("es") and c[:-2] in aliases: return aliases[c[:-2]]
    g = guess(c)
    for a, k in by_suffix:
        if c.endswith(" " + a) or (c.startswith(a + " ") and fits(k, g)): return k
    padded = " " + c + " "
    for a, k in by_suffix:
        if len(a) >= 5 and (" " + a + " ") in padded and fits(k, g): return k
    return None


def resolve(raw):
    r = resolve_text(raw)
    if r: return r
    for m in re.findall(r"\((.*?)\)", raw):
        r = resolve_text(m)
        if r: return r
    return None


def get(url, tries=4):
    for t in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Barkeep-coverage (github.com/Schnubbirunkel/Barkeep)"})
            return urllib.request.urlopen(req, timeout=60).read()
        except Exception as e:
            print("retry", url, e, file=sys.stderr); time.sleep(3 + 5 * t)
    raise SystemExit("failed: " + url)


report = []


def section(title, names):
    total = sum(names.values())
    miss = Counter({n: c for n, c in names.items() if resolve(n) is None})
    report.append(f"### {title}: {len(names)} distinct names, {total} uses, unresolved {len(miss)} names / {sum(miss.values())} uses")
    for n, c in miss.most_common(600):
        report.append(f"{c}\t{n}")
    report.append("")


# TheCocktailDB: every drink, by first letter
cdb = Counter()
for ch in "abcdefghijklmnopqrstuvwxyz0123456789":
    d = json.loads(get("https://www.thecocktaildb.com/api/json/v1/1/search.php?f=" + ch))
    for drink in d.get("drinks") or []:
        for i in range(1, 16):
            v = (drink.get(f"strIngredient{i}") or "").strip()
            if v: cdb[v] += 1
    time.sleep(0.3)
for row in json.loads(get("https://www.thecocktaildb.com/api/json/v1/1/list.php?i=list")).get("drinks") or []:
    cdb.setdefault(row["strIngredient1"].strip(), 0)
section("TheCocktailDB", cdb)

# Community collection: the real 'ingredients' column
com = Counter()
text = get("https://huggingface.co/datasets/erwanlc/cocktails_recipe_no_brand/resolve/main/train.csv").decode("utf-8")
csv.field_size_limit(10**8)
for row in csv.DictReader(io.StringIO(text)):
    try: pairs = ast.literal_eval(row.get("ingredients") or "[]")
    except Exception: continue
    for p in pairs:
        if len(p) >= 2 and str(p[1]).strip(): com[str(p[1]).strip()] += 1
section("Community", com)

open(sys.argv[1] if len(sys.argv) > 1 else "coverage.txt", "w").write("\n".join(report))
print("\n".join(l for l in report if l.startswith("###")))
