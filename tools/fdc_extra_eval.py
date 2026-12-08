"""Ocena dodatkowych zrodel USDA (FNDDS, Foundation Foods) PRZED decyzja o dolaczeniu: (1) pokrycie LUK ze zbiorow rozwojowych 1-2 (wiersze z niepustym `must`, dla ktorych zaden produkt
obecnego korpusu nie spelnia `must` i nie jest zabroniony); (2) wagi miar (cup/tbsp/tsp, sztuka) dla 30 najczestszych fraz zbiorow; (3) rozmiar i szacunek wplywu na indeks.
Korpus obecny = USDA SR Legacy (opis + aliasy slownika) + Matvaretabellen + CIQUAL (nazwy EN) + baza PL OFF v3. Dopasowanie jak w testach zbiorow kontrolnych (slowa `must` w nazwach/opisie,
`forbid` po CALYCH slowach w nazwie i opisie). Zbiory 1-2 sa ROZWOJOWE (zanieczyszczone strojeniem) — wynik nie jest miara jakosci, tylko pokryciem.

Uzycie: python -I tools/fdc_extra_eval.py [--out-dir C:/Gry/BioOS-eval/fdc-new-out]
"""
import argparse, collections, csv, gzip, io, os, re, sys, unicodedata

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "app", "src", "main", "assets"); G = os.path.join(ROOT, "app", "src", "test", "resources", "gold")
csv.field_size_limit(10 ** 7)


def fold(s):
    s = unicodedata.normalize("NFKD", (s or "").lower().replace("ł", "l"))
    return "".join(c for c in s if not unicodedata.combining(c))


def read_asset(path):
    out = []; cols = None
    for l in io.open(path, encoding="utf-8"):
        l = l.rstrip("\n")
        if l.startswith("#cols"): cols = l.split("\t")[1:]; continue
        if l.startswith("#") or not l.strip(): continue
        f = l.split("\t"); f += [""] * (len(cols) - len(f)); out.append(dict(zip(cols, f)))
    return out


def load_usda_like(path, aliases=None):
    items = []
    for r in read_asset(path):
        names = [r["description"]] + (aliases or {}).get(r["fdc_id"], [])
        items.append({"hay": " " + fold(" | ".join(names)) + " ", "own": " " + fold(r["description"]) + " ", "hh": {k: float(v) for k, v in (p.split("=") for p in r["household"].split(";") if "=" in p)},
                      "pieces": [p for p in r["portions"].split("|") if p], "desc": r["description"], "id": r["fdc_id"]})
    return items


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); ap.add_argument("--out-dir", default=r"C:\Gry\BioOS-eval\fdc-new-out")
    a = ap.parse_args()
    # aliasy slownika (PL/EN) dla pozycji SR
    al = collections.defaultdict(list)
    for l in io.open(os.path.join(A, "ingredient_dict.tsv"), encoding="utf-8"):
        if l.startswith("#") or not l.strip(): continue
        f = l.rstrip("\n").split("\t")
        if f[0].isdigit(): al[f[0]] += [x for x in (f[1].split("|") + f[2].split("|")) if x]
    sr = load_usda_like(os.path.join(A, "usda_sr_legacy.tsv"), al)
    cur = list(sr)
    for fn in ("matvare_foods.tsv", "ciqual_foods.tsv"):
        for r in read_asset(os.path.join(A, fn)):
            nm = r.get("name_en") or r.get("name") or ""
            cur.append({"hay": " " + fold(nm) + " ", "own": " " + fold(nm) + " ", "hh": {}, "pieces": [], "desc": nm, "id": fn})
    n_off = 0
    p = os.path.join(ROOT, "tools", "out", "off_pl_v3.tsv.gz")
    if os.path.exists(p):
        lines = [l for l in io.TextIOWrapper(gzip.open(p), encoding="utf-8") if not l.startswith("#")]
        for r in csv.DictReader(lines, delimiter="\t"):
            if r.get("quality", "ok") != "ok": continue
            nm = r["product_name"] + " " + r["brands"]; cur.append({"hay": " " + fold(nm) + " ", "own": " " + fold(r["product_name"]) + " ", "hh": {}, "pieces": [], "desc": nm, "id": "off"}); n_off += 1
    extra = {"FNDDS": load_usda_like(os.path.join(a.out_dir, "fndds_foods.tsv")), "Foundation": load_usda_like(os.path.join(a.out_dir, "foundation_foods.tsv"))}
    print("korpus obecny: %d (SR %d, Matvare+CIQUAL %d, OFF PL v3 %d); dodatkowe: FNDDS %d, Foundation %d" % (len(cur), len(sr), len(cur) - len(sr) - n_off, n_off, len(extra["FNDDS"]), len(extra["Foundation"])))

    rows = []
    for fn in ("control_set.tsv", "control_set_2.tsv"):
        for i, r in enumerate(csv.reader(io.open(os.path.join(G, fn), encoding="utf-8"), delimiter="\t")):
            if i == 0 or len(r) < 4: continue
            rows.append({"set": fn[:-4], "recipe": r[0], "lang": r[1], "phrase": r[2], "must": r[3].strip(), "forbid": r[4] if len(r) > 4 else ""})

    def matcher(row):
        alts = [[fold(w).strip() for w in alt.split("+")] for alt in row["must"].split("|")]
        fb = [re.compile(r"(?<![a-z0-9])" + re.escape(x.strip()) + r"(?![a-z0-9])") for x in (fold(row["forbid"]).split("|")) if x.strip()]
        return lambda it: any(all(w in it["hay"] for w in alt) for alt in alts) and not any(f.search(it["own"]) for f in fb)

    gap = []; with_must = [r for r in rows if r["must"] != "-"]
    for r in with_must:
        m = matcher(r)
        if not any(m(it) for it in cur): gap.append((r, m))
    print("wiersze z niepustym must: %d; luki (zaden produkt obecnego korpusu nie spelnia must): %d wierszy" % (len(with_must), len(gap)))
    uniq = collections.OrderedDict()
    for r, m in gap: uniq.setdefault((r["lang"], r["phrase"].lower()), (r, m))
    print("luki unikalnych fraz: %d" % len(uniq))
    fill = {k: {n: [it["desc"] for it in items if m(it)][:2] for n, items in extra.items()} for k, (r, m) in uniq.items()}
    for n in extra: print("  wypelnia FNDDS/Foundation -> %-10s %d z %d fraz" % (n, sum(1 for k in fill if fill[k][n]), len(uniq)))
    print("  wypelnia przynajmniej jedno z nich: %d z %d" % (sum(1 for k in fill if any(fill[k].values())), len(uniq)))
    with io.open(os.path.join(a.out_dir, "luki_pokrycie.tsv"), "w", encoding="utf-8", newline="\n") as w:
        w.write("jezyk\tfraza\tFNDDS (przyklady)\tFoundation (przyklady)\n")
        for k in uniq: w.write("%s\t%s\t%s\t%s\n" % (k[0], k[1], " ; ".join(fill[k]["FNDDS"]), " ; ".join(fill[k]["Foundation"])))

    # 30 najczestszych fraz: wagi miar
    cnt = collections.Counter(); first = {}
    for r in with_must:
        k = (fold(r["phrase"]).strip()); cnt[k] += 1; first.setdefault(k, r)
    top = [k for k, _ in cnt.most_common(30)]
    print("\n30 najczestszych fraz (wiersze obu zbiorow) — wagi miar: cup/tbsp/tsp (g) i waga sztuki w produktach pasujacych do must")
    now_h = now_p = add_h = add_p = 0; lines = []
    for k in top:
        r = first[k]; m = matcher(r)
        hh_now = {}; pc_now = False
        for it in sr:
            if m(it):
                for u, v in it["hh"].items(): hh_now.setdefault(u, v)
                pc_now = pc_now or bool(it["pieces"])
        hh_add = {}; pc_add = False
        for n, items in extra.items():
            for it in items:
                if m(it):
                    for u, v in it["hh"].items(): hh_add.setdefault(u, v)
                    pc_add = pc_add or bool(it["pieces"])
        h_now = bool(hh_now); h_after = bool(hh_now or hh_add); p_now = pc_now; p_after = pc_now or pc_add
        now_h += h_now; add_h += (h_after and not h_now); now_p += p_now; add_p += (p_after and not p_now)
        lines.append("%-26s x%-3d SR: miary %-18s sztuka %-3s | +FNDDS/Foundation: miary %-18s sztuka %s" % (r["phrase"][:26], cnt[k], ",".join(sorted(hh_now)) or "-", "tak" if pc_now else "-", ",".join(sorted(hh_add)) or "-", "tak" if pc_add else "-"))
    print("\n".join(lines))
    print("\nz 30 fraz: SR ma miary domowe dla %d, dodatkowe zrodla dokladaja miary dla kolejnych %d; waga sztuki: SR %d, dodatkowe doklada %d" % (now_h, add_h, now_p, add_p))

    # (3) lista braków z projektu (decyzja 61: czego brakowało w Matvaretabellen/USDA SR) oraz wiersze zbiorów 1-2 oznaczone „brak produktu” (must = -)
    GAPS = [("mascarpone", ["mascarpone"]), ("ricotta", ["ricotta"]), ("parmezan", ["parmesan"]), ("feta", ["feta"]), ("skrobia ziemniaczana", ["potato", "starch"]),
            ("kasza gryczana", ["buckwheat"]), ("kasza jaglana/proso", ["millet"]), ("maka zytnia", ["rye", "flour"]), ("maka orkiszowa", ["spelt"]), ("maka kokosowa", ["coconut", "flour"]),
            ("jogurt grecki", ["greek"]), ("kefir", ["kefir"]), ("maslanka", ["buttermilk"]), ("twarog / farmer cheese", ["farmer"]), ("twarog / quark", ["quark"]), ("smietana (sour cream)", ["sour", "cream"]),
            ("smietana 30-36% (heavy)", ["heavy"]), ("proszek do pieczenia", ["baking", "powder"]), ("zurawina suszona", ["cranberr", "dried"]), ("syrop klonowy", ["maple", "syrup"])]
    cur_names = {"SR": sr, "Matvare+CIQUAL": [x for x in cur if x["id"] in ("matvare_foods.tsv", "ciqual_foods.tsv")], "FNDDS": extra["FNDDS"], "Foundation": extra["Foundation"]}
    print("\nLISTA BRAKOW (liczba pasujacych pozycji w zrodle; przyklad):")
    for label, kws in GAPS:
        cells = []
        for n, items in cur_names.items():
            hit = [it for it in items if all(k in it["own"] for k in kws)]
            cells.append("%s %d%s" % (n, len(hit), (" (" + hit[0]["desc"][:34] + ")") if hit else ""))
        print("%-26s %s" % (label, " | ".join(cells)))
    print("\nWIERSZE brak produktu (must = -) w zbiorach 1-2: %d" % sum(1 for r in rows if r["must"] == "-"))
    for r in rows:
        if r["must"] == "-": print("  %s | %s | %s" % (r["set"], r["lang"], r["phrase"]))


if __name__ == "__main__":
    main()
