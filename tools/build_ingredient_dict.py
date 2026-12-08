"""Buduje słownik składników PL/EN -> pozycja USDA SR Legacy (asset `ingredient_dict.tsv`) z propozycji `tools/lexicon/ingredient_proposals.tsv`.

Półautomatycznie: propozycje podają tylko nazwy i słowa kluczowe; pozycję USDA wybiera skrypt z pliku `usda_sr_legacy.tsv`, a KOD kontroluje wynik:
  1. kategoria pozycji = oczekiwana kategoria i nie jest to kategoria nieogólna; kcal zgodne z 4B+4W+9T (z poprawką na błonnik);
  2. WALIDATOR ALIASÓW (reguła użytkownika, nie osłabiać):
     a) kwalifikator stanu/formy w aliasie (puszka, mrożony, suszony, kiszony, surowy, gotowany, zielony, czarny, żytni, pszenny, owocowy, bez cukru, light, ...) musi mieć odpowiednik w opisie pozycji USDA, inaczej alias jest ODRZUCANY;
     b) kwalifikator w opisie pozycji (sweetened, with fruit, lean only, creamed, dry mix, ...) nieobecny w żadnym aliasie wiersza = FLAGA (raport, bez usuwania);
     c) alias, który w polskiej bazie (OFF, nazwa dokładnie taka sama) ma kcal/100 g różniące się od pozycji USDA o >25% (mediana ≥2 trafień) = FLAGA;
     d) jeden alias = jedna pozycja: ten sam alias w dwóch wierszach (poza grupami „do wyboru”) = drugi ODRZUCANY.
  3. Wiersze z prefiksem `?` w pierwszej kolumnie tworzą grupę „do wyboru”: te same nazwy w wielu wierszach = lista kandydatów BEZ domyślnego (rozpoznawacz zwraca Choose).
Pozycje niespełniające kontroli 1 NIE trafiają do słownika. Liczby odżywcze nigdy nie pochodzą z propozycji.

Użycie: python -I tools/build_ingredient_dict.py [--sheet C:/.../arkusz.tsv] [--sheet-size 60]
"""
import argparse, collections, gzip, io, os, random, re, statistics, sys

NON_GENERIC = {"Baby Foods", "Fast Foods", "Restaurant Foods", "American Indian/Alaska Native Foods", "Meals, Entrees, and Side Dishes"}

# (wyrażenie w aliasie złożonym -> wyrażenie w opisie USDA, które musi wystąpić)
QUAL = [
    (r"puszk|konserw|canned|\bcan\b", r"canned"), (r"mrozon|frozen", r"frozen"), (r"suszon|dried|dehydrated", r"dried|dehydrated|dry"),
    (r"kiszon|pickled|\bdill\b|kosher dill", r"pickl|dill|sauerkraut|fermented"), (r"surow|\braw\b|uncooked", r"\braw\b|uncooked"),
    (r"gotowan|ugotowan|cooked|boiled", r"cooked|boiled"), (r"smazon|fried", r"fried|pan-fried|stir-fried"), (r"pieczon|baked|roasted", r"baked|roasted"),
    (r"zielon|green", r"green"), (r"czarn|black", r"black|ripe"), (r"zytni|rye", r"\brye\b"), (r"pszenn|wheat(?!\s*bread)", r"wheat"),
    (r"pelnoziarn|(?<![a-z])razow|whole.?wheat|wholemeal", r"whole-wheat|whole wheat|whole-grain|whole grain"), (r"owocow|\bfruit", r"fruit"),
    (r"bez cukru|unsweetened|sugar.free", r"unsweetened|no sugar|without sugar|sugar free|not sweetened"), (r"slodzon|sweetened", r"sweetened"),
    (r"light|lekki|odtluszczon|low.?fat|reduced fat|fat.free|nonfat|chud", r"reduced fat|low fat|lowfat|light|lite|fat free|nonfat|skim|lean"),
    (r"bezglutenow|gluten.free", r"gluten"), (r"wedzon|smoked", r"smoked|cured|bacon|ham"), (r"swiez|\bfresh\b", r"fresh|raw"),
]
DESC_QUAL = ["sweetened", "with fruit", "lean only", "creamed", "dry mix", "reduced fat", "fat free", "canned", "frozen", "dried", "cooked", "unenriched", "without salt", "low sodium"]
ALIAS_FOR_DESC = {  # kwalifikator opisu -> wyrażenie, które powinno wystąpić w którymś aliasie, żeby pozycja nie była „ukrytym wariantem”
    "sweetened": r"slodzon|sweetened|dried|suszon|craisins", "with fruit": r"owoc|fruit", "lean only": r"lean|chud|polednic|schab|fillet|steak|tenderloin|loin",
    "creamed": r"cream|kremow|smietan|twarog|cottage|quark|farmer", "dry mix": r"proszek|mix|dry|budyn|pudding", "reduced fat": r"light|lekki|chud|reduced|low",
    "fat free": r"chud|fat free|nonfat|skim|odtluszcz", "canned": r"puszk|konserw|canned|can\b", "frozen": r"mrozon|frozen", "dried": r"suszon|dried|dry|rodzynk|raisin|prune|craisins",
    "cooked": r"gotowan|ugotowan|cooked|boiled|fried|smazon|pieczon|baked|roasted|pan-fried|jajecznic|na twardo", "unenriched": r".", "without salt": r"niesol|unsalted|without salt|bez soli", "low sodium": r".",
}


def fold(s):
    t = s.lower()
    for a, b in zip("ąćęłńóśźż", "acelnoszz"):
        t = t.replace(a, b)
    return t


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


ATWATER_EXCEPTIONS = {"Vanilla extract", "Leavening agents, baking powder, double-acting, sodium aluminum sulfate"}


def atwater_ok(f, desc):
    if desc in ATWATER_EXCEPTIONS or "alcoholic" in desc.lower() or f["kcal"] < 5:
        return True
    hi = 4 * f["p"] + 4 * f["c"] + 9 * f["f"]; lo = hi - 4 * f["fib"]
    return f["kcal"] <= 1.25 * hi + 25 and f["kcal"] >= 0.75 * lo - 25


def load_ref(path, prefix, source):
    """Zwalidowane assety Matvaretabellen/CIQUAL (ten sam format): id -> pozycja. Odwołanie w propozycjach: M:01.263 / C:9530."""
    out = {}
    if not os.path.exists(path):
        return out
    for line in io.open(path, encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        c = line.rstrip("\n").split("\t")
        if len(c) < 6 or not c[2].strip():
            continue
        out[prefix + c[0]] = {"id": prefix + c[0], "cat": source, "desc": c[2], "kcal": float(c[5] or 0), "p": 0, "f": 0, "c": 0, "fib": 0, "tokens": tok(c[2])}
    return out


def pl_kcal_by_name(path):
    d = collections.defaultdict(list)
    try:
        with gzip.open(path, "rt", encoding="utf-8") as fh:
            next(fh)
            for l in fh:
                c = l.rstrip("\n").split("\t")
                try:
                    d[fold(c[1]).strip()].append(float(c[4]))
                except (ValueError, IndexError):
                    pass
    except OSError:
        pass
    return d


def load_families(path="tools/lexicon/alias_families.tsv"):
    out = []
    for line in io.open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        c = line.split("\t")
        out.append((re.compile(c[0]), re.compile(c[1]), re.compile(c[2]) if len(c) > 2 and c[2] else None))
    return out


def family_problem(alias_fold, desc_fold, families):
    """Alias z rodziny (np. „twarog”) musi trafiać w opis tej rodziny i nie w opis rodziny przeciwnej; zwraca powód odrzucenia albo None."""
    for alias_re, need, forbid in families:
        if alias_re.search(alias_fold):
            if not need.search(desc_fold):
                return "rodzina '%s': opis nie zawiera '%s'" % (alias_re.pattern, need.pattern)
            if forbid and forbid.search(desc_fold):
                return "rodzina '%s': opis zawiera zabronione '%s'" % (alias_re.pattern, forbid.pattern)
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--usda", default="app/src/main/assets/usda_sr_legacy.tsv"); ap.add_argument("--proposals", default="tools/lexicon/ingredient_proposals.tsv")
    ap.add_argument("--out", default="app/src/main/assets/ingredient_dict.tsv"); ap.add_argument("--pl", default="tools/out/off_pl_v2.tsv.gz")
    ap.add_argument("--sheet"); ap.add_argument("--sheet-size", type=int, default=60)
    a = ap.parse_args()
    FAMILIES = load_families()
    foods = load_usda(a.usda); plk = pl_kcal_by_name(a.pl)
    refs = {}
    refs.update(load_ref(os.path.join(os.path.dirname(a.usda), "matvare_foods.tsv"), "M:", "Matvaretabellen"))
    refs.update(load_ref(os.path.join(os.path.dirname(a.usda), "ciqual_foods.tsv"), "C:", "CIQUAL"))
    rows = []; failed = []; relaxed = []
    for ln, line in enumerate(io.open(a.proposals, encoding="utf-8"), 1):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        c = line.split("\t")
        if len(c) not in (4, 5, 6):
            failed.append((ln, line[:50], "zły format")); continue
        choose = c[0].startswith("?")
        pl, en, kw, cat = c[0].lstrip("?").split("|"), c[1].split("|"), c[2], c[3]
        note = c[4].strip() if len(c) >= 5 else ""
        is_default = len(c) == 6 and c[5].strip().lower() == "tak"
        if is_default and not cat.startswith("U:"):
            failed.append((ln, pl[0], "domyślny=tak dozwolony tylko dla pozycji USDA z kategorii przyprawy/zioła")); continue
        if cat.startswith("U:"):                              # pozycja USDA wskazana wprost po numerze (bez wyboru po słowach kluczowych)
            uf = next((f for f in foods if f["id"] == cat[2:]), None)
            if uf is None:
                failed.append((ln, pl[0], "brak pozycji USDA %s" % cat[2:])); continue
            if is_default and uf["cat"] != "Spices and Herbs":
                failed.append((ln, pl[0], "domyślny=tak tylko dla kategorii Spices and Herbs, a pozycja jest z: %s (oleje, masło, sery, mąki, cukier, miód — nigdy domyślnie)" % uf["cat"])); continue
            rows.append({"pl": pl, "en": en, "f": uf, "rl": False, "choose": choose, "ln": ln, "note": note, "default": is_default}); continue
        if cat.startswith(("M:", "C:")):                      # pozycja z Matvaretabellen / CIQUAL: bezpośrednio po identyfikatorze (rekord już zwalidowany przy budowie assetu)
            rf = refs.get(cat)
            if rf is None:
                failed.append((ln, pl[0], "brak pozycji %s w assetach" % cat)); continue
            rows.append({"pl": pl, "en": en, "f": rf, "rl": False, "choose": choose, "ln": ln, "note": note}); continue
        want = tok(" ".join(w for w in kw.split() if not w.startswith("!"))); ban = set(tok(" ".join(w[1:] for w in kw.split() if w.startswith("!"))))
        pool = [f for f in foods if f["cat"] == cat and f["cat"] not in NON_GENERIC]
        chosen = None; used = want
        for drop in range(0, 3):
            used = want[:len(want) - drop] if drop else want
            if len(used) < 3 and drop:
                break
            cand = [f for f in pool if all(t in f["tokens"] for t in used) and not (ban & set(f["tokens"]))]
            if cand:
                cand.sort(key=lambda f: (len(f["tokens"]) - len(used), int(f["id"]))); chosen = (cand[0], drop > 0); break
        if not chosen:
            failed.append((ln, pl[0], "brak pozycji w kategorii %s dla: %s" % (cat, kw))); continue
        f, rl = chosen
        if not atwater_ok(f, f["desc"]):
            failed.append((ln, pl[0], "kcal niezgodne z makro: %s (%s kcal)" % (f["desc"], f["kcal"]))); continue
        rows.append({"pl": pl, "en": en, "f": f, "rl": rl, "choose": choose, "ln": ln, "note": note})
        if rl:
            relaxed.append((pl[0], f["desc"], used))

    # ---- walidator aliasów ----
    rejected = []; flags_desc = []; flags_kcal = []; dup = []
    claimed = {}
    for r in rows:
        f = r["f"]; dfold = fold(f["desc"])
        good_pl = []; good_en = []
        for names, dest in ((r["pl"], good_pl), (r["en"], good_en)):
            for n in names:
                nf = fold(n)
                fam_why = family_problem(nf, dfold, FAMILIES)
                if fam_why:
                    rejected.append((n, f["desc"], fam_why)); continue
                bad = next((q for q in QUAL if re.search(q[0], nf) and not re.search(q[1], dfold)), None)
                if bad:
                    rejected.append((n, f["desc"], "kwalifikator '%s' bez odpowiednika w opisie" % bad[0])); continue
                if not r["choose"]:
                    if nf in claimed and claimed[nf] != f["id"]:
                        dup.append((n, f["desc"], claimed[nf])); continue
                    claimed[nf] = f["id"]
                dest.append(n)
                ks = plk.get(nf)
                if ks and len(ks) >= 2 and f["kcal"] > 0:
                    med = statistics.median(ks)
                    if abs(med - f["kcal"]) / f["kcal"] > 0.25:
                        flags_kcal.append((n, f["desc"], f["kcal"], med, len(ks)))
        allnames = " ".join(fold(x) for x in r["pl"] + r["en"])
        for q in DESC_QUAL:
            if re.search(r"(?<![a-z])" + re.escape(q) + r"(?![a-z])", dfold) and not re.search(ALIAS_FOR_DESC.get(q, "."), allnames):
                flags_desc.append((r["pl"][0], f["desc"], q))
        r["pl"], r["en"] = good_pl, good_en
    rows = [r for r in rows if r["pl"] or r["en"]]

    with io.open(a.out, "w", encoding="utf-8", newline="\n") as w:
        w.write("# Slownik skladnikow PL/EN -> pozycja USDA SR Legacy. Zbudowany tools/build_ingredient_dict.py z propozycji i skontrolowany kodem (kategoria, kcal vs makro, kwalifikatory aliasow, jeden alias = jedna pozycja). Liczby nie sa tu przechowywane: tylko wskazanie pozycji (fdc_id).\n")
        w.write("#cols\tid\tpl\ten\topis\tkategoria\trelaxed\tchoose\tnotatka\tdomyslny\n")
        for r in rows:
            f = r["f"]
            w.write("\t".join([f["id"], "|".join(r["pl"]), "|".join(r["en"]), f["desc"], f["cat"], "1" if r["rl"] else "0", "1" if r["choose"] else "0", r.get("note", "").replace("\t", " "), "1" if r.get("default") else "0"]) + "\n")
    print("pozycji w słowniku: %d (wierszy w grupach „do wyboru”: %d); odrzuconych wierszy: %d" % (len(rows), sum(1 for r in rows if r["choose"]), len(failed)))
    for ln, name, why in failed:
        print("  ODRZUCONO WIERSZ (linia %d) %s: %s" % (ln, name, why))
    print("WALIDATOR ALIASÓW: odrzucone aliasy (kwalifikator): %d; duplikaty aliasu: %d; flagi opisu (kwalifikator USDA bez aliasu): %d; flagi kcal vs PL baza (>25%%): %d" % (len(rejected), len(dup), len(flags_desc), len(flags_kcal)))
    for n, d, why in rejected:
        print("  ALIAS ODRZUCONY '%s' -> %s: %s" % (n, d, why))
    for n, d, other in dup:
        print("  DUPLIKAT ALIASU '%s' (%s) już przypisany do %s" % (n, d, other))
    for n, d, q in flags_desc:
        print("  FLAGA OPISU %s -> %s: opis ma '%s', aliasy nie" % (n, d, q))
    for n, d, k, med, cnt in flags_kcal:
        print("  FLAGA KCAL alias '%s' -> %s (%s kcal) vs mediana PL %s kcal z %d produktów" % (n, d, k, med, cnt))
    for name, desc, used in relaxed:
        print("  ZŁAGODZONO %s -> %s (użyte: %s)" % (name, desc, " ".join(used)))
    if a.sheet:
        rnd = random.Random(20261120)
        sample = rnd.sample(rows, min(a.sheet_size, len(rows)))
        with io.open(a.sheet, "w", encoding="utf-8", newline="\n") as w:
            w.write("nr\tnazwa_PL\tnazwa_EN\tpozycja_USDA\tkategoria\tkcal/100g\tB\tT\tW\tdo_wyboru\tOCENA(OK/BŁĄD)\tuwagi\n")
            for i, r in enumerate(sample, 1):
                f = r["f"]
                w.write("\t".join([str(i), " | ".join(r["pl"][:3]), " | ".join(r["en"][:2]), f["desc"], f["cat"], str(f["kcal"]), str(f["p"]), str(f["f"]), str(f["c"]), "tak" if r["choose"] else "", "", ""]) + "\n")


if __name__ == "__main__":
    main()
