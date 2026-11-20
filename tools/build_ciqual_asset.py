"""Buduje z CIQUAL 2020 (ANSES; wersja angielska, Excel z Zenodo 10.5281/zenodo.4770202) zwarty asset `ciqual_foods.tsv` w TYM SAMYM formacie co `matvare_foods.tsv`.

Harmonizacja definicji (per źródło, nie sklejana ślepo): energia = kcal wg rozporządzenia UE 1169/2011; węglowodany „Carbohydrate” = dostępne (bez błonnika, definicja UE) — jak „Karbo” w Matvaretabellen;
błonnik „Fibres”; wartości „< x” (poniżej granicy oznaczalności) dla MAKROSKŁADNIKÓW = 0, dla mikro = brak danych (NULL, nie zero); „-” = brak danych; „traces” = 0 dla makro. Witamina E w CIQUAL to mg/100 g (bez gwarancji α-TE) — w aplikacji oznaczana jako przybliżenie.
Walidacja KAŻDEGO rekordu jak w Matvaretabellen (tools/sources_config.py); odrzucone → `tools/lexicon/ciqual_validation_report.txt`.
Użycie: python -I -X utf8 tools/build_ciqual_asset.py (wymaga pliku z tools/sources_config.py i xlrd w PYLIB; bez pliku — wyłączony)
"""
import io, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sources_config as C

COLS = {"kcal": "Energy, Regulation EU No 1169/2011 (kcal/100g)", "kj": "Energy, Regulation EU No 1169/2011 (kJ/100g)", "protein": "Protein (g/100g)", "carbs": "Carbohydrate (g/100g)", "fat": "Fat (g/100g)",
        "fiber": "Fibres (g/100g)", "alcohol": "Alcohol (g/100g)", "sodium_mg": "Sodium (mg/100g)", "potassium_mg": "Potassium (mg/100g)", "calcium_mg": "Calcium (mg/100g)", "iron_mg": "Iron (mg/100g)",
        "magnesium_mg": "Magnesium (mg/100g)", "zinc_mg": "Zinc (mg/100g)", "selenium_ug": "Selenium (µg/100g)", "vitd_ug": "Vitamin D (µg/100g)", "phosphorus_mg": "Phosphorus (mg/100g)",
        "vitc_mg": "Vitamin C (mg/100g)", "vite_mg_ate": "Vitamin E (mg/100g)", "folate_ug": "Vitamin B9 or Folate (µg/100g)", "b12_ug": "Vitamin B12 (µg/100g)"}
MACRO = ("kcal", "kj", "protein", "carbs", "fat", "fiber", "alcohol")
OUT_ORDER = ["protein", "fat", "carbs", "fiber", "alcohol", "sodium_mg", "potassium_mg", "calcium_mg", "iron_mg", "magnesium_mg", "zinc_mg", "selenium_ug", "vitd_ug", "phosphorus_mg", "vitc_mg", "vite_mg_ate", "folate_ug", "b12_ug"]
STATE_RULES = [("canned", r"canned|tinned|in a tin"), ("dried", r"dried|dehydrated|powder"), ("cooked", r"\bcooked\b|boiled|steamed|stewed|roasted|baked|fried|grilled|prepared"), ("raw", r"\braw\b|uncooked|fresh")]


def num(v, macro):
    s = str(v).strip().replace(",", ".")
    if s in ("", "-"):
        return None
    if s.startswith("<") or s.lower() == "traces":
        return 0.0 if macro else None
    try:
        return float(s)
    except ValueError:
        return None


def fmt(v):
    if v is None:
        return ""
    s = ("%.3f" % v).rstrip("0").rstrip(".")
    return s or "0"


def state(name):
    n = name.lower()
    for s, rx in STATE_RULES:
        if re.search(rx, n):
            return s
    return ""


def main():
    import zipfile  # noqa: F401
    if not os.path.exists(C.CIQUAL_XLS):
        print("CIQUAL: brak pliku zrodlowego (%s) — wczytywacz wylaczony, nic nie zbudowano." % C.CIQUAL_XLS); return 0
    sys.path.insert(0, C.PYLIB)
    import xlrd
    sh = xlrd.open_workbook(C.CIQUAL_XLS).sheet_by_index(0)
    head = [str(sh.cell_value(0, c)) for c in range(sh.ncols)]
    idx = {k: head.index(v) for k, v in COLS.items()}
    rows, rejected = [], []
    for r in range(1, sh.nrows):
        code = str(int(float(sh.cell_value(r, head.index("alim_code")))))
        name = str(sh.cell_value(r, head.index("alim_nom_eng"))).strip()
        grp = str(sh.cell_value(r, head.index("alim_grp_nom_eng"))).strip() + " / " + str(sh.cell_value(r, head.index("alim_ssgrp_nom_eng"))).strip()
        v = {k: num(sh.cell_value(r, i), k in MACRO) for k, i in idx.items()}
        why = None
        if v["kcal"] is None or v["protein"] is None or v["fat"] is None or v["carbs"] is None:
            why = "brak kcal albo makro (B/T/W)"
        else:
            fib = v["fiber"] or 0.0; alc = v["alcohol"] or 0.0
            est = 4 * v["protein"] + 9 * v["fat"] + 4 * v["carbs"] + 2 * fib + 7 * alc
            if abs(v["kcal"] - est) > max(C.KCAL_TOLERANCE_REL * max(v["kcal"], est), C.KCAL_TOLERANCE_ABS):
                why = "kcal %.0f vs makro %.0f (poza tolerancja)" % (v["kcal"], est)
            elif v["kj"] is not None and v["kcal"] > 5 and abs(v["kj"] - 4.184 * v["kcal"]) > 0.04 * 4.184 * v["kcal"] + 10:
                why = "kJ %.0f vs kcal %.0f niezgodne" % (v["kj"], v["kcal"])
            elif v["protein"] + v["fat"] + v["carbs"] + fib + alc > C.MACRO_SUM_MAX:
                why = "suma makro %.1f g > 100 g" % (v["protein"] + v["fat"] + v["carbs"] + fib + alc)
        if why:
            rejected.append((code, name, why)); continue
        cols = [code, grp.replace("\t", " "), name.replace("\t", " "), "", state(name), fmt(v["kcal"])] + [fmt(v[k]) for k in OUT_ORDER] + ["", ""]
        rows.append("\t".join(cols))
    out = os.path.join(C.ASSETS, "ciqual_foods.tsv")
    with io.open(out, "w", encoding="utf-8", newline="\n") as w:
        w.write("# CIQUAL 2020 (ANSES, French food composition table), wersja angielska, wydanie 2020-07-07. Zrodlo: Zenodo 10.5281/zenodo.4770202 (licencja cc-by-4.0 wg Zenodo; ANSES/data.gouv.fr: Licence Ouverte fr-lo). Pobrane 2026-11-20.\n")
        w.write("# Wartosci na 100 g; kcal wg UE 1169/2011; weglowodany dostepne (bez blonnika); '<x' dla makro = 0, dla mikro = brak danych; witamina E w mg (bez gwarancji alfa-TE).\n")
        w.write("#cols\tfood_id\tgroup\tname_en\tname_nb\tstate\tkcal\t" + "\t".join(OUT_ORDER) + "\tdl_g\tpieces\n")
        for line in sorted(rows):
            w.write(line + "\n")
    rep = os.path.join(C.REPORTS, "ciqual_validation_report.txt")
    with io.open(rep, "w", encoding="utf-8", newline="\n") as w:
        w.write("CIQUAL 2020: rekordow zrodlowych %d, zaakceptowanych %d, odrzuconych %d\n" % (sh.nrows - 1, len(rows), len(rejected)))
        for code, name, why in rejected:
            w.write("ODRZUCONO %s | %s | %s\n" % (code, name, why))
    print("CIQUAL: zrodlo %d, zaakceptowano %d, odrzucono %d; asset %s (%d KB)" % (sh.nrows - 1, len(rows), len(rejected), out, os.path.getsize(out) // 1024))
    return 0


if __name__ == "__main__":
    sys.exit(main())
