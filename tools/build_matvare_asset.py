"""Buduje z Matvaretabellen (Mattilsynet, norweska tabela składu żywności; API https://www.matvaretabellen.no/api/) zwarty asset `matvare_foods.tsv`.

Wejście (poza repozytorium): en_foods.json + nb_foods.json (ten sam zestaw foodId, dwa języki). Wartości na 100 g części jadalnej, bez przeliczeń, poza jednostkami: witamina D µg (zostaje µg; aplikacja przelicza na IU ×40).
Walidacja KAŻDEGO rekordu przed dodaniem (reguły w tools/sources_config.py): komplet makro (B, T, W), kcal zgodne z 4B+9T+4W+2·błonnik+7·alkohol (±20% albo ±25 kcal), kJ ≈ 4,184·kcal (±4%), suma B+T+W+błonnik+alkohol <= 100,5 g.
Odrzucone trafiają do raportu `tools/lexicon/matvare_validation_report.txt`. Harmonizacja: węglowodany „Karbo” = węglowodany ogółem bez błonnika (jak w definicji źródła); błonnik osobno; energia z pola `calories` (kcal), `energy` (kJ).
Użycie: python -I -X utf8 tools/build_matvare_asset.py
"""
import io, json, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sources_config as C

NUT = [("Protein", "protein"), ("Fett", "fat"), ("Karbo", "carbs"), ("Fiber", "fiber"), ("Alko", "alcohol"), ("Na", "sodium_mg"), ("K", "potassium_mg"), ("Ca", "calcium_mg"), ("Fe", "iron_mg"), ("Mg", "magnesium_mg"),
       ("Zn", "zinc_mg"), ("Se", "selenium_ug"), ("Vit D", "vitd_ug"), ("P", "phosphorus_mg"), ("Vit C", "vitc_mg"), ("Vit E", "vite_mg_ate"), ("Folat", "folate_ug"), ("Vit B12", "b12_ug")]
STATE_RULES = [("canned", r"canned|tinned"), ("dried", r"dried|dehydrated|powder"), ("cooked", r"\bcooked\b|boiled|steamed|stewed|roasted|baked|fried|grilled|prepared"), ("raw", r"\braw\b|uncooked|fresh")]


def state(name):
    n = name.lower()
    for s, rx in STATE_RULES:
        if re.search(rx, n):
            return s
    return ""


def fmt(v):
    if v is None:
        return ""
    s = ("%.3f" % v).rstrip("0").rstrip(".")
    return s or "0"


def main():
    en = {f["foodId"]: f for f in json.load(io.open(os.path.join(C.MATVARE_DIR, "en_foods.json"), encoding="utf-8"))["foods"]}
    nb = {f["foodId"]: f for f in json.load(io.open(os.path.join(C.MATVARE_DIR, "nb_foods.json"), encoding="utf-8"))["foods"]}
    groups = {g["foodGroupId"]: g["name"] for g in json.load(io.open(os.path.join(C.MATVARE_DIR, "en_food-groups.json"), encoding="utf-8"))["foodGroups"]}
    rows, rejected = [], []
    for fid, f in en.items():
        q = {c["nutrientId"]: c.get("quantity") for c in f["constituents"]}
        kcal = f.get("calories", {}).get("quantity"); kj = f.get("energy", {}).get("quantity")
        p, t, w = q.get("Protein"), q.get("Fett"), q.get("Karbo")
        fib = q.get("Fiber") or 0.0; alc = q.get("Alko") or 0.0
        why = None
        if kcal is None or p is None or t is None or w is None:
            why = "brak kcal albo makro (B/T/W)"
        else:
            est = 4 * p + 9 * t + 4 * w + 2 * fib + 7 * alc
            if abs(kcal - est) > max(C.KCAL_TOLERANCE_REL * max(kcal, est), C.KCAL_TOLERANCE_ABS):
                why = "kcal %.0f vs makro %.0f (poza tolerancją)" % (kcal, est)
            elif kj is not None and kcal > 5 and abs(kj - 4.184 * kcal) > 0.04 * 4.184 * kcal + 10:
                why = "kJ %.0f vs kcal %.0f niezgodne" % (kj, kcal)
            elif p + t + w + fib + alc > C.MACRO_SUM_MAX:
                why = "suma makro %.1f g > 100 g" % (p + t + w + fib + alc)
        if why:
            rejected.append((fid, f["foodName"], why)); continue
        dl = next((pp["quantity"] for pp in f.get("portions", []) if pp.get("portionUnit") == "dl"), None)
        stk = [("%s=%s" % (pp.get("portionName", "").replace("|", "/").replace("=", ":")[:30], fmt(pp["quantity"]))) for pp in f.get("portions", []) if pp.get("portionUnit") == "stk" and pp.get("unit") == "g"][:3]
        cols = [fid, groups.get(f["foodGroupId"].split(".")[0], f["foodGroupId"]).replace("\t", " "), f["foodName"].replace("\t", " "), nb[fid]["foodName"].replace("\t", " "), state(f["foodName"]), fmt(kcal)]
        cols += [fmt(q.get(k)) for k, _ in NUT] + [fmt(dl), "|".join(stk)]
        rows.append("\t".join(cols))
    out = os.path.join(C.ASSETS, "matvare_foods.tsv")
    with io.open(out, "w", encoding="utf-8", newline="\n") as w:
        w.write("# Matvaretabellen (Norwegian Food Composition Database), Mattilsynet (Norwegian Food Safety Authority). Zrodlo: https://www.matvaretabellen.no/api/ — pobrane 2026-11-20 (tabela aktualizowana raz w roku, jesienia).\n")
        w.write("# Wartosci na 100 g czesci jadalnej, bez przeliczen (witamina D w ug, witamina E w mg-ATE, kcal z pola calories). Zrodlo prosi o podanie Matvaretabellen jako zrodla. Licencja CC BY 4.0; cytowanie: The Norwegian Food Composition Table 2026. The Norwegian Food Safety Authority. www.matvaretabellen.no (matvaretabellen.no) (wersja 2026, pobrane 2026-11-20; MATVARE_NOTICE.txt).\n")
        w.write("#cols\tfood_id\tgroup\tname_en\tname_nb\tstate\tkcal\t" + "\t".join(n for _, n in NUT) + "\tdl_g\tpieces\n")
        for r in sorted(rows):
            w.write(r + "\n")
    rep = os.path.join(C.REPORTS, "matvare_validation_report.txt")
    with io.open(rep, "w", encoding="utf-8", newline="\n") as w:
        w.write("Matvaretabellen: rekordow zrodlowych %d, zaakceptowanych %d, odrzuconych %d\n" % (len(en), len(rows), len(rejected)))
        for fid, name, why in rejected:
            w.write("ODRZUCONO %s | %s | %s\n" % (fid, name, why))
    print("Matvaretabellen: zrodlo %d, zaakceptowano %d, odrzucono %d; asset %s (%d KB)" % (len(en), len(rows), len(rejected), out, os.path.getsize(out) // 1024))


if __name__ == "__main__":
    main()
