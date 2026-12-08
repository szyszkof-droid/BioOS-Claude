#!/usr/bin/env python3
"""
Rekordy "typowy produkt z OFF" (decyzja uzytkownika 2026-11-23): mediana wartosci z zwalidowanych produktow OFF PL dla kategorii z
tools/lexicon/typical_products.tsv. Wejscie: off_pl_v3.tsv.gz (tylko status OK) + off_pl_v3.meta.json (data zrzutu).

Dla kazdej kategorii: produkty pasujace do tagow kategorii (any) ORAZ wyrazenia nazwy, bez wykluczen; min. N (domyslnie 15);
mediana kcal/B/T/W (+ blonnik/cukry/sol/nasycone gdy sa u >= polowy produktow), rozrzut kcal p25-p75.
Rozrzut (p75-p25)/mediana > 25% => mode "choose" (tylko "do wyboru"), inaczej "estimate" (rekord z "!" i "do potwierdzenia").
Za maly N => brak rekordu (powod w raporcie). Proweniencja zawsze w polu provenance.

Wyjscie (out-dir): off_typical.tsv (rekordy), off_typical_report.txt (N, mediana, p25-p75, tryb, przyklady produktow).
Uzycie: python -I tools/build_off_typical.py [--in tools/out/off_pl_v3.tsv.gz] [--out-dir tools/out]
"""
import argparse
import csv
import gzip
import json
import os
import re
import statistics
import sys
import unicodedata

SPREAD_MAX = 0.25
DEFAULT_MIN_N = 15


def fold(s):
    s = unicodedata.normalize("NFKD", (s or "").lower().replace("ł", "l"))
    return "".join(c for c in s if not unicodedata.combining(c))


def num(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return None


def pct(vals, q):
    v = sorted(vals)
    k = (len(v) - 1) * q
    lo, hi = int(k), min(int(k) + 1, len(v) - 1)
    return v[lo] + (v[hi] - v[lo]) * (k - lo)


def load_specs(path):
    specs = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip() or line.startswith("id\t"):
                continue
            p = line.rstrip("\n").split("\t")
            p += [""] * (10 - len(p))
            specs.append({"id": p[0], "name": p[1], "cats": {c for c in p[2].split(",") if c}, "req": re.compile(p[3]) if p[3] else None,
                          "excl": re.compile(p[4]) if p[4] else None, "min_n": int(p[5] or DEFAULT_MIN_N),
                          "fat_min": num(p[6]), "fat_max": num(p[7]), "phrases": p[8], "group": p[9], "name_re": p[3], "name_not": p[4]})
    return specs


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--in", dest="inp", default=os.path.join("tools", "out", "off_pl_v3.tsv.gz"))
    ap.add_argument("--out-dir", default=os.path.join("tools", "out"))
    ap.add_argument("--specs", default=os.path.join("tools", "lexicon", "typical_products.tsv"))
    ap.add_argument("--assets", default=os.path.join("app", "src", "main", "assets", "typical_off.tsv"), help="zasob dla aplikacji (rekordy typowe)")
    a = ap.parse_args()
    meta_path = os.path.join(os.path.dirname(os.path.abspath(a.inp)), "off_pl_v3.meta.json")
    snap = json.load(open(meta_path, encoding="utf-8")).get("snapshot_date", "?") if os.path.exists(meta_path) else "?"
    specs = load_specs(a.specs)
    csv.field_size_limit(10 ** 7)
    with gzip.open(a.inp, "rt", encoding="utf-8", newline="") as f:
        lines = [l for l in f if not l.startswith("#")]                 # wiersz metadanych "#bioos-off-pl ..." przed naglowkiem
        rows = [r for r in csv.DictReader(lines, delimiter="\t") if r.get("quality", "ok") == "ok"]   # tylko quality=ok (bez dq i niespojnych)
    out, report = [], ["Typowe produkty OFF PL — zrzut %s, produktow zwalidowanych w wejsciu: %d" % (snap, len(rows)), ""]
    for s in specs:
        sel = []
        for r in rows:
            name = fold(r["product_name"] + " " + r.get("generic_name", ""))
            cats = set(r["categories_tags"].split(","))
            if s["cats"] and not (s["cats"] & cats):
                continue
            if s["req"] and not s["req"].search(name):
                continue
            if s["excl"] and s["excl"].search(name):
                continue
            if num(r["energy-kcal_100g"]) is None:
                continue
            if "off_dq:" in r.get("flags", ""):        # flaga bledu jakosci OFF (wartosci odzywcze) — poza medianami (decyzja uzytkownika)
                continue
            fat = num(r["fat_100g"])
            if (s["fat_min"] is not None or s["fat_max"] is not None) and fat is None:
                continue
            if s["fat_min"] is not None and fat < s["fat_min"]:
                continue
            if s["fat_max"] is not None and fat > s["fat_max"]:
                continue
            sel.append(r)
        n = len(sel)
        if n < s["min_n"]:
            report.append("[BRAK]   %-18s N=%d < %d — rekord NIE powstaje" % (s["id"], n, s["min_n"]))
            out.append({"id": s["id"], "name": s["name"], "mode": "missing", "n": str(n), "kcal": "", "protein": "", "fat": "", "carbs": "", "fiber": "", "sugars": "",
                        "salt": "", "saturated": "", "kcal_p25": "", "kcal_p75": "", "provenance": "brak danych: %d produktow OFF < %d" % (n, s["min_n"]),
                        "phrases": s["phrases"], "group": s["group"], "name_re": s["name_re"], "name_not": s["name_not"]})
            continue
        kc = [num(r["energy-kcal_100g"]) for r in sel]
        med = statistics.median(kc)
        p25, p75 = pct(kc, 0.25), pct(kc, 0.75)
        spread = (p75 - p25) / med if med else 9.9
        mode = "choose" if spread > SPREAD_MAX else "estimate"

        def med_of(col, need_half=False):
            v = [num(r[col]) for r in sel if num(r[col]) is not None]
            if not v or (need_half and len(v) < n / 2):
                return ""
            return ("%.2f" % statistics.median(v)).rstrip("0").rstrip(".")

        prov = "mediana z %d produktow OFF, rozrzut kcal %.0f-%.0f (p25-p75), zrzut z %s" % (n, p25, p75, snap)
        out.append({"id": s["id"], "name": s["name"], "mode": mode, "n": str(n), "kcal": med_of("energy-kcal_100g"), "protein": med_of("proteins_100g"),
                    "fat": med_of("fat_100g"), "carbs": med_of("carbohydrates_100g"), "fiber": med_of("fiber_100g", True),
                    "sugars": med_of("sugars_100g", True), "salt": med_of("salt_100g", True), "saturated": med_of("saturated-fat_100g", True),
                    "kcal_p25": "%.0f" % p25, "kcal_p75": "%.0f" % p75, "provenance": prov, "phrases": s["phrases"], "group": s["group"], "name_re": s["name_re"], "name_not": s["name_not"]})
        report.append("[%-8s] %-18s N=%-4d kcal %.0f (p25-p75 %.0f-%.0f, rozrzut %.0f%%)  B %s T %s W %s" % (
            mode.upper(), s["id"], n, med, p25, p75, spread * 100, med_of("proteins_100g"), med_of("fat_100g"), med_of("carbohydrates_100g")))
        for r in sel[:3]:
            report.append("             np. %s | %s | %s kcal" % (r["code"], r["product_name"][:50], r["energy-kcal_100g"]))
    cols = ["id", "name", "mode", "n", "kcal", "protein", "fat", "carbs", "fiber", "sugars", "salt", "saturated", "kcal_p25", "kcal_p75", "provenance", "phrases", "group", "name_re", "name_not"]
    with open(os.path.join(a.out_dir, "off_typical.tsv"), "w", encoding="utf-8", newline="\n") as w:
        w.write("\t".join(cols) + "\n")
        for r in out:
            w.write("\t".join(r[c] for c in cols) + "\n")
    # zasob dla aplikacji (mode: estimate = pewne z "!", choose = tylko do wyboru, missing = brak danych); komentarz # z metadanymi zrzutu
    mp = json.load(open(meta_path, encoding="utf-8")) if os.path.exists(meta_path) else {}
    with open(a.assets, "w", encoding="utf-8", newline="\n") as w:
        w.write("#bioos-typical-off\tsnapshot_date=%s\thf_commit=%s\tmin_n=%d\tspread_max=%s\n" % (snap, mp.get("hf_commit", ""), DEFAULT_MIN_N, SPREAD_MAX))
        w.write("\t".join(cols) + "\n")
        for r in out:
            w.write("\t".join(r[c] for c in cols) + "\n")
    with open(os.path.join(a.out_dir, "off_typical_report.txt"), "w", encoding="utf-8") as w:
        w.write("\n".join(report) + "\n")
    print("\n".join(report))


if __name__ == "__main__":
    main()
