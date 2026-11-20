"""Buduje słownik składników PL/EN -> pozycja USDA (asset `ingredient_dict.tsv`) z propozycji `tools/lexicon/ingredient_proposals.tsv`.

Półautomatycznie: propozycje podają tylko nazwy i słowa kluczowe; pozycję USDA wybiera skrypt z pliku `usda_sr_legacy.tsv`, a KOD kontroluje wynik:
  - kategoria pozycji = oczekiwana kategoria z propozycji i nie jest to kategoria nieogólna,
  - kcal zgodne z 4B+4W+9T (tolerancja 25% lub 25 kcal; napoje alkoholowe i woda pomijane),
  - wszystkie słowa kluczowe w opisie (w razie braku kolejno zdejmowane od końca, wynik oznaczony `relaxed` i wymaga przeglądu).
Pozycje niespełniające kontroli NIE trafiają do słownika (lista w raporcie). Liczby odżywcze nigdy nie pochodzą z propozycji.

Użycie: python -I tools/build_ingredient_dict.py [--sheet C:/.../arkusz.tsv] [--sheet-size 60]
"""
import argparse, io, random, re, sys

NON_GENERIC = {"Baby Foods", "Fast Foods", "Restaurant Foods", "American Indian/Alaska Native Foods", "Meals, Entrees, and Side Dishes"}


def tok(s):
    out = []
    for w in re.findall(r"[a-z0-9%.']+", s.lower().replace("'", "")):
        w = w.strip(".")
        if len(w) > 3 and w.endswith("s") and not w.endswith("ss"):
            w = w[:-1]
        if w:
            out.append(w)
    return out


def load_usda(path):
    cats = {}; foods = []
    for line in io.open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if line.startswith("#cat\t"):
            c = line.split("\t"); cats[c[1]] = c[2]
        elif line and not line.startswith("#"):
            c = line.split("\t")
            foods.append({"id": c[0], "cat": cats.get(c[1], "?"), "desc": c[2], "kcal": float(c[4]), "p": float(c[5]), "f": float(c[6]), "c": float(c[7]), "fib": float(c[8] or 0), "tokens": tok(c[2])})
    return foods


# Jawne wyjątki od kontroli kcal (potwierdzone w danych): ekstrakt waniliowy ma kalorie z alkoholu etylowego; proszek do pieczenia — węglowodany nieprzyswajalne (mineralne), kcal w USDA niższe niż 4B+4W+9T.
ATWATER_EXCEPTIONS = {"Vanilla extract", "Leavening agents, baking powder, double-acting, sodium aluminum sulfate"}


def atwater_ok(f, desc):
    if desc in ATWATER_EXCEPTIONS or "alcoholic" in desc.lower() or f["kcal"] < 5:
        return True
    hi = 4 * f["p"] + 4 * f["c"] + 9 * f["f"]; lo = hi - 4 * f["fib"]      # błonnik jest w węglowodanach, ale ma mniej kcal
    return f["kcal"] <= 1.25 * hi + 25 and f["kcal"] >= 0.75 * lo - 25


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--usda", default="app/src/main/assets/usda_sr_legacy.tsv"); ap.add_argument("--proposals", default="tools/lexicon/ingredient_proposals.tsv")
    ap.add_argument("--out", default="app/src/main/assets/ingredient_dict.tsv"); ap.add_argument("--sheet"); ap.add_argument("--sheet-size", type=int, default=60)
    ap.add_argument("--report", default=None)
    a = ap.parse_args()
    foods = load_usda(a.usda)
    rows = []; failed = []; relaxed = []
    for ln, line in enumerate(io.open(a.proposals, encoding="utf-8"), 1):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        c = line.split("\t")
        if len(c) != 4:
            failed.append((ln, line[:50], "zły format")); continue
        pl, en, kw, cat = c[0].split("|"), c[1].split("|"), c[2], c[3]
        want = [t for t in tok(" ".join(w for w in kw.split() if not w.startswith("!")))]
        ban = set(tok(" ".join(w[1:] for w in kw.split() if w.startswith("!"))))
        pool = [f for f in foods if f["cat"] == cat and f["cat"] not in NON_GENERIC]
        chosen = None; used = want
        for drop in range(0, 3):
            used = want[:len(want) - drop] if drop else want
            if len(used) < 3 and drop:                                                  # złagodzenie tylko, gdy zostają ≥3 słowa kluczowe
                break
            cand = [f for f in pool if all(t in f["tokens"] for t in used) and not (ban & set(f["tokens"]))]
            if cand:
                cand.sort(key=lambda f: (len(f["tokens"]) - len(used), int(f["id"])))
                chosen = (cand[0], drop > 0); break
        if not chosen:
            failed.append((ln, pl[0], "brak pozycji w kategorii %s dla: %s" % (cat, kw))); continue
        f, rl = chosen
        if not atwater_ok(f, f["desc"]):
            failed.append((ln, pl[0], "kcal niezgodne z makro: %s (%s kcal)" % (f["desc"], f["kcal"]))); continue
        rows.append((pl, en, f, rl))
        if rl:
            relaxed.append((pl[0], f["desc"], used))
    with io.open(a.out, "w", encoding="utf-8", newline="\n") as w:
        w.write("# Slownik skladnikow PL/EN -> pozycja USDA SR Legacy. Zbudowany tools/build_ingredient_dict.py z propozycji i skontrolowany kodem (kategoria, kcal vs makro). Liczby nie sa tu przechowywane: tylko wskazanie pozycji (fdc_id).\n")
        w.write("#cols\tfdc_id\tpl\ten\topis_usda\tkategoria\trelaxed\n")
        for pl, en, f, rl in rows:
            w.write("\t".join([f["id"], "|".join(pl), "|".join(en), f["desc"], f["cat"], "1" if rl else "0"]) + "\n")
    out = sys.stdout
    print("pozycji w słowniku: %d (złagodzonych słów kluczowych: %d); odrzuconych przez kontrolę: %d" % (len(rows), len(relaxed), len(failed)))
    for ln, name, why in failed:
        print("  ODRZUCONO (linia %d) %s: %s" % (ln, name, why))
    for name, desc, used in relaxed:
        print("  ZŁAGODZONO %s -> %s (użyte: %s)" % (name, desc, " ".join(used)))
    if a.sheet:
        rnd = random.Random(20261120)
        sample = rnd.sample(rows, min(a.sheet_size, len(rows)))
        with io.open(a.sheet, "w", encoding="utf-8", newline="\n") as w:
            w.write("nr\tnazwa_PL\tnazwa_EN\tpozycja_USDA\tkategoria\tkcal/100g\tB\tT\tW\tzłagodzone\tOCENA(OK/BŁĄD)\tuwagi\n")
            for i, (pl, en, f, rl) in enumerate(sample, 1):
                w.write("\t".join([str(i), " | ".join(pl[:3]), " | ".join(en[:2]), f["desc"], f["cat"], str(f["kcal"]), str(f["p"]), str(f["f"]), str(f["c"]), "tak" if rl else "", "", ""]) + "\n")
        print("arkusz:", a.sheet, len(sample))


if __name__ == "__main__":
    main()
