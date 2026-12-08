"""Buduje z publicznych plików USDA FoodData Central SR Legacy (2018-04, domena publiczna) zwarty asset aplikacji `usda_sr_legacy.tsv`.

Użycie (pliki USDA rozpakowane POZA repozytorium):
  python -I tools/build_usda_asset.py --src C:/Gry/BioOS-eval/usda-full/x/FoodData_Central_sr_legacy_food_csv_2018-04 --out app/src/main/assets/usda_sr_legacy.tsv

Zawartość: tylko pozycje z kompletnymi kcal/białko/tłuszcz/węglowodany; tylko śledzone składniki; wartości dokładnie z pliku (nic nie jest liczone ani zgadywane,
poza kcal = kJ/4,184, gdy brak kcal — tak samo jak w FdcImporter). Puste pole = brak danych w pliku (NIE zero).
Kolumny: fdc_id, kategoria(id), opis, nazwy_potoczne(|), kcal, białko, tłuszcz, węgle, błonnik, Na, K, Mg, Zn, Se, witD(IU), Ca, Fe, P, witC, witE(alfa-tokoferol), foliany(DFE), B12, miary(cup/tbsp/tsp g na jednostkę), porcje("opis=g|…", do 3)
"""
import argparse, csv, io, sys, collections

NUT = [("1008", "kcal"), ("1003", "protein"), ("1004", "fat"), ("1005", "carbs"), ("1079", "fiber"), ("1093", "sodium"), ("1092", "potassium"), ("1090", "magnesium"),
       ("1095", "zinc"), ("1103", "selenium"), ("1110", "vitd_iu"), ("1087", "calcium"), ("1089", "iron"), ("1091", "phosphorus"), ("1162", "vitc"), ("1109", "vite"),
       ("1190", "folate_dfe"), ("1178", "b12")]
KJ = "1062"
BAD_COMMON = ("URMIS", "family style", "KFC", "school lunch", "Latino food", "Applebees", "Fridays")


def rows(path):
    with io.open(path, encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f)


def fmt(v):
    if v is None:
        return ""
    s = ("%.3f" % v).rstrip("0").rstrip(".")
    return s if s else "0"


def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--src", required=True); ap.add_argument("--out", required=True)
    a = ap.parse_args()
    S = a.src.rstrip("/\\") + "/"
    cats = {r["id"]: r["description"] for r in rows(S + "food_category.csv")}
    foods = {r["fdc_id"]: r for r in rows(S + "food.csv")}
    wanted = {n for n, _ in NUT} | {KJ}
    vals = collections.defaultdict(dict)
    for r in rows(S + "food_nutrient.csv"):
        if r["nutrient_id"] in wanted and r["fdc_id"] in foods:
            try:
                vals[r["fdc_id"]][r["nutrient_id"]] = float(r["amount"])
            except ValueError:
                pass
    common = collections.defaultdict(list)
    for r in rows(S + "food_attribute.csv"):
        if r["food_attribute_type_id"] == "1000":
            v = r["value"].strip()
            if v and not any(b.lower() in v.lower() for b in BAD_COMMON) and v not in common[r["fdc_id"]]:
                common[r["fdc_id"]].append(v)
    household = collections.defaultdict(dict); portions = collections.defaultdict(list)
    for r in rows(S + "food_portion.csv"):
        try:
            amt = float(r["amount"]); g = float(r["gram_weight"])
        except ValueError:
            continue
        if amt <= 0 or g <= 0:
            continue
        mod = r["modifier"].strip().lower(); per = g / amt
        if mod in ("cup", "tbsp", "tsp"):
            household[r["fdc_id"]].setdefault(mod, per)
        elif mod and len(portions[r["fdc_id"]]) < 3:
            portions[r["fdc_id"]].append("%s=%s" % (mod.replace("|", "/").replace("=", ":")[:40], fmt(per)))
    out = []
    skipped = 0
    for fid, f in foods.items():
        v = vals.get(fid, {})
        kcal = v.get("1008", v[KJ] / 4.184 if KJ in v else None)
        if kcal is None or any(k not in v for k in ("1003", "1004", "1005")):
            skipped += 1; continue
        cols = [fid, f["food_category_id"], f["description"].replace("\t", " "), "|".join(common.get(fid, [])).replace("\t", " "), fmt(round(kcal))]
        for nid, _ in NUT[1:]:
            cols.append(fmt(v.get(nid)))
        h = household.get(fid, {})
        cols.append(";".join("%s=%s" % (k, fmt(h[k])) for k in ("cup", "tbsp", "tsp") if k in h))
        cols.append("|".join(portions.get(fid, [])))
        out.append("\t".join(cols))
    with io.open(a.out, "w", encoding="utf-8", newline="\n") as w:
        w.write("# USDA FoodData Central, SR Legacy (wydanie kwiecien 2018), domena publiczna (CC0 1.0, deklaracja na fdc.nal.usda.gov). Sugerowana atrybucja (prosba, nie wymog): U.S. Department of Agriculture, Agricultural Research Service, Beltsville Human Nutrition Research Center, FoodData Central. Zwarta kopia wybranych pol; wartosci na 100 g bez zmian.\n")
        for cid, name in sorted(cats.items(), key=lambda x: int(x[0])):
            w.write("#cat\t%s\t%s\n" % (cid, name))
        w.write("#cols\t" + "\t".join(["fdc_id", "cat", "description", "common"] + [n for _, n in NUT] + ["household", "portions"]) + "\n")
        for l in sorted(out, key=lambda s: int(s.split("\t")[0])):
            w.write(l + "\n")
    print("pozycji:", len(out), "pominiętych (niekompletne kcal/makro):", skipped)


if __name__ == "__main__":
    main()
