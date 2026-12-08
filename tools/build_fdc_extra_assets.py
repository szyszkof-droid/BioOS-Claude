"""Buduje zwarte zasoby z USDA FoodData Central FNDDS (Survey, 2021-2023, wydanie 10/2024) i Foundation Foods (wydanie 10/2026) w TYM SAMYM formacie co `usda_sr_legacy.tsv`
(patrz `tools/build_usda_asset.py`), do PRZEGLĄDU przez użytkownika. Wynik trafia POZA repozytorium (domyślnie C:\\Gry\\BioOS-eval\\fdc-new-out); do aplikacji nie jest dołączany bez decyzji.

Użycie (pliki rozpakowane poza repo, każdy zestaw w osobnym katalogu):
  python -I tools/build_fdc_extra_assets.py --fndds <katalog z food.csv FNDDS> --foundation <katalog z food.csv Foundation> [--out C:/Gry/BioOS-eval/fdc-new-out]

Zasady: wartości dokładnie z pliku, pusty = brak (NIE zero); pozycje bez kcal/białko/tłuszcz/węglowodany pomijane i liczone w raporcie. Energia: 1008, a gdy brak — 2048/2047 (Atwater, Foundation), a gdy brak — kJ/4,184.
FNDDS: identyfikatory składników w food_nutrient to NUMERY składników (`nutrient_nbr`), nie `id` — wykrywane automatycznie. Foundation: tylko `data_type = foundation_food` (nie próbki i zakupy).
Miary: FNDDS (`portion_description` np. „1 cup”, „1 tablespoon”, „1 medium”), Foundation (`measure_unit` + `modifier`); g na jednostkę = gram_weight / ilość.
Licencja: do potwierdzenia z oficjalnej strony USDA FDC (strony pobierania/dokumentacji nie zawierają wzmianki o CC0 — sprawdzone 2026-11-23); wcześniejsze założenie projektu: domena publiczna.
"""
import argparse, collections, csv, glob, gzip, io, os, re, sys

csv.field_size_limit(10 ** 7)
NUT = [("1008", "kcal"), ("1003", "protein"), ("1004", "fat"), ("1005", "carbs"), ("1079", "fiber"), ("1093", "sodium"), ("1092", "potassium"), ("1090", "magnesium"),
       ("1095", "zinc"), ("1103", "selenium"), ("1110", "vitd_iu"), ("1087", "calcium"), ("1089", "iron"), ("1091", "phosphorus"), ("1162", "vitc"), ("1109", "vite"),
       ("1190", "folate_dfe"), ("1178", "b12")]
KJ = "1062"; ENERGY_ALT = ("2048", "2047")


def rows(path):
    with io.open(path, encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f)


def fmt(v):
    if v is None:
        return ""
    s = ("%.3f" % v).rstrip("0").rstrip(".")
    return s if s else "0"


def frac(s):
    s = s.strip()
    m = re.fullmatch(r"(\d+)\s+(\d+)/(\d+)", s)
    if m: return int(m[1]) + int(m[2]) / int(m[3])
    m = re.fullmatch(r"(\d+)/(\d+)", s)
    if m: return int(m[1]) / int(m[2])
    try: return float(s)
    except ValueError: return None


UNIT = {"cup": "cup", "cups": "cup", "tablespoon": "tbsp", "tablespoons": "tbsp", "tbsp": "tbsp", "teaspoon": "tsp", "teaspoons": "tsp", "tsp": "tsp"}


def parse_fndds_portion(desc):
    """„1 cup”, „1/2 cup”, „2 tablespoons” -> (jednostka domowa, ilość); „1 medium”, „1 slice” -> (opis bez ilości, ilość); nic sensownego -> None."""
    m = re.match(r"^\s*((?:\d+\s+)?\d+/\d+|\d+(?:\.\d+)?)\s+(.+?)\s*$", desc or "")
    if not m: return None
    q = frac(m[1]); rest = m[2].strip().lower()
    if not q or q <= 0: return None
    w = rest.split()[0].strip(",;()")
    if w in UNIT: return UNIT[w], q
    rest = re.sub(r"\s*\(.*?\)", "", rest)[:40]
    return (rest, q) if rest and "quantity not specified" not in rest else None


def build(src, name, kind, nutmap_mode=None):
    S = src.rstrip("/\\") + os.sep
    foods = {}
    keep = None
    if kind == "foundation":
        keep = {r["fdc_id"] for r in rows(S + "foundation_food.csv")}
    cats = {}
    if kind == "fndds":
        cats = {r["wweia_food_category"]: r["wweia_food_category_description"] for r in rows(S + "wweia_food_category.csv")}
        wweia = {r["fdc_id"]: r["wweia_category_number"] for r in rows(S + "survey_fndds_food.csv")}
    else:
        cats = {r["id"]: r["description"] for r in rows(S + "food_category.csv")}
    for r in rows(S + "food.csv"):
        if kind == "fndds" and r["data_type"] == "survey_fndds_food": foods[r["fdc_id"]] = (r["description"], wweia.get(r["fdc_id"], ""))
        elif kind == "foundation" and r["fdc_id"] in keep and r["data_type"] == "foundation_food": foods[r["fdc_id"]] = (r["description"], r["food_category_id"])
    ids = {r["id"] for r in rows(S + "nutrient.csv")}; nbr2id = {r["nutrient_nbr"]: r["id"] for r in rows(S + "nutrient.csv")}
    fn = list(rows(S + "food_nutrient.csv"))
    in_ids = sum(1 for r in fn[:20000] if r["nutrient_id"] in ids); in_nbr = sum(1 for r in fn[:20000] if r["nutrient_id"] in nbr2id)
    use_nbr = in_nbr > in_ids * 1.0 + 0 and in_ids < 0.5 * min(20000, len(fn))
    wanted = {n for n, _ in NUT} | {KJ} | set(ENERGY_ALT)
    vals = collections.defaultdict(dict)
    for r in fn:
        if r["fdc_id"] not in foods: continue
        nid = nbr2id.get(r["nutrient_id"], r["nutrient_id"]) if use_nbr else r["nutrient_id"]
        if nid in wanted:
            try: vals[r["fdc_id"]][nid] = float(r["amount"])
            except ValueError: pass
    mu = {r["id"]: r["name"].strip().lower() for r in rows(S + "measure_unit.csv")}
    household = collections.defaultdict(dict); portions = collections.defaultdict(list)
    for r in rows(S + "food_portion.csv"):
        fid = r["fdc_id"]
        if fid not in foods: continue
        try: g = float(r["gram_weight"])
        except ValueError: continue
        if g <= 0: continue
        if kind == "fndds":
            p = parse_fndds_portion(r.get("portion_description", ""))
            if not p: continue
            unit, q = p
        else:
            try: q = float(r["amount"] or 1.0)
            except ValueError: q = 1.0
            if q <= 0: continue
            u = mu.get(r["measure_unit_id"], ""); unit = UNIT.get(u) or UNIT.get((r.get("modifier") or "").strip().lower()) or ((r.get("modifier") or "").strip().lower() or (r.get("portion_description") or "").strip().lower() or (u if u not in ("undetermined", "") else ""))
            if not unit: continue
        per = g / q
        if unit in ("cup", "tbsp", "tsp"): household[fid].setdefault(unit, per)
        elif len(portions[fid]) < 3 and not any(x.startswith(unit.replace("|", "/")[:40] + "=") for x in portions[fid]): portions[fid].append("%s=%s" % (unit.replace("|", "/").replace("=", ":")[:40], fmt(per)))
    out = []; skipped = 0
    for fid, (desc, cat) in foods.items():
        v = vals.get(fid, {})
        kcal = v.get("1008", v.get("2048", v.get("2047", v[KJ] / 4.184 if KJ in v else None)))
        if kcal is None or any(k not in v for k in ("1003", "1004", "1005")): skipped += 1; continue
        cols = [fid, cat, desc.replace("\t", " "), "", fmt(round(kcal))]
        for nid, _ in NUT[1:]: cols.append(fmt(v.get(nid)))
        h = household.get(fid, {})
        cols.append(";".join("%s=%s" % (k, fmt(h[k])) for k in ("cup", "tbsp", "tsp") if k in h)); cols.append("|".join(portions.get(fid, [])))
        out.append("\t".join(cols))
    return out, cats, skipped, len(foods), use_nbr


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--fndds", required=True); ap.add_argument("--foundation", required=True); ap.add_argument("--out", default=r"C:\Gry\BioOS-eval\fdc-new-out")
    a = ap.parse_args(); os.makedirs(a.out, exist_ok=True)
    for kind, src, title in (("fndds", a.fndds, "USDA FoodData Central, FNDDS 2021-2023 (wydanie 10/2024)"), ("foundation", a.foundation, "USDA FoodData Central, Foundation Foods (wydanie 10/2026)")):
        out, cats, skipped, total, use_nbr = build(src, kind, kind)
        p = os.path.join(a.out, "%s_foods.tsv" % kind)
        with io.open(p, "w", encoding="utf-8", newline="\n") as w:
            w.write("# %s. U.S. Department of Agriculture, Agricultural Research Service. Zwarta kopia wybranych pol; wartosci na 100 g bez zmian. Licencja: do potwierdzenia.\n" % title)
            for cid, nm in sorted(cats.items(), key=lambda x: (not x[0].isdigit(), int(x[0]) if x[0].isdigit() else 0)): w.write("#cat\t%s\t%s\n" % (cid, nm))
            w.write("#cols\t" + "\t".join(["fdc_id", "cat", "description", "common"] + [n for _, n in NUT] + ["household", "portions"]) + "\n")
            for l in sorted(out, key=lambda s: int(s.split("\t")[0])): w.write(l + "\n")
        with open(p, "rb") as f: raw = f.read()
        gz = len(gzip.compress(raw, 9))
        print("%-10s pozycji w zrodle %5d, w pliku %5d, pominietych (bez kcal/makro) %4d, nutrient_id jako numery: %s, plik %.0f KB, gz %.0f KB" % (kind, total, len(out), skipped, use_nbr, len(raw) / 1024, gz / 1024))


if __name__ == "__main__":
    main()
