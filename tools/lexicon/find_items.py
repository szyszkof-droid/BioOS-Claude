"""Pomocnik: szuka pozycji w assetach (USDA SR Legacy, Matvaretabellen, CIQUAL) po slowach; uzycie: python -I -X utf8 tools/lexicon/find_items.py "oil canola" "cloves ground" ..."""
import io, sys
A = "app/src/main/assets/"
def rows(name, idcol, desccol, cat=None):
    for l in io.open(A + name, encoding="utf-8"):
        if l.startswith("#") or not l.strip(): continue
        c = l.rstrip("\n").split("\t"); yield c
usda = [("%s" % c[0], c[1] if len(c) > 1 else "", c) for c in rows("usda_sr_legacy.tsv", 0, 1)]
for q in sys.argv[1:]:
    ws = q.lower().split(); print("==", q)
    n = 0
    for c in rows("usda_sr_legacy.tsv", 0, 1):
        t = " ".join(c[:3]).lower()
        if all(w in t for w in ws) and n < 6: print("  U", c[0], "|", c[1][:80], "|", c[2][:70] if len(c) > 2 else ""); n += 1
    for nm, pre in (("matvare_foods.tsv", "M:"), ("ciqual_foods.tsv", "C:")):
        n = 0
        for c in rows(nm, 0, 2):
            if all(w in c[2].lower() for w in ws) and n < 5: print("  " + pre[0], pre + c[0], "|", c[2][:70], "|", c[5], "kcal"); n += 1
