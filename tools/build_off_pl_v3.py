#!/usr/bin/env python3
"""
Buduje polska baze Open Food Facts z OFICJALNEGO zrzutu Parquet (Hugging Face: openfoodfacts/product-database, food.parquet) — bez API.

Zrzut jest pobierany RECZNIE (jeden plik ok. 7,2 GB) do C:\\Gry\\BioOS-eval\\dane-zrodlowe\\off\\food.parquet (poza repozytorium):
  curl -L -C - -o food.parquet https://huggingface.co/datasets/openfoodfacts/product-database/resolve/main/food.parquet
Skrypt liczy SHA-256 pliku i zapisuje go w metadanych (porownaj z naglowkiem X-Linked-ETag odpowiedzi HF).

Wymaga pyarrow (poza repozytorium: pip install --target C:\\Gry\\BioOS-eval\\pylib_off pyarrow; sciezka z BIOOS_PYLIB_OFF).
Uzycie: python -I tools/build_off_pl_v3.py [--parquet PLIK] [--out-dir tools/out] [--snapshot-date RRRR-MM-DD]

Wyniki (out-dir):
  off_pl_v3.tsv.gz            JEDEN plik: wiersz metadanych "#bioos-off-pl ..." + kolumny stare i nowe; kolumna quality = ok | dq (flaga jakosci OFF) |
                              inconsistent (nasza walidacja) — dq/inconsistent NIE sa "pewne", w aplikacji z ostrzezeniem "dane niespojne w OFF"
  off_pl_v3_rejected.tsv      odrzucone (brak nazwy/makro, zly EAN, zakresy) z przyczyna — do przegladu
  off_pl_v3.meta.json         wersja zrzutu, data, liczby, odrzucenia, parametry walidacji
  off_pl_v3_report.txt        raport (liczby + przyklady na kazda przyczyne)

Reguly walidacji (nie osabiac bez decyzji uzytkownika): tolerancje z tools/sources_config.py (KCAL_TOLERANCE_REL/ABS, MACRO_SUM_MAX).
Licencja: Open Food Facts — baza ODbL, zawartosc DbCL. Atrybucja w aplikacji ("O aplikacji").
"""
import argparse
import gzip
import hashlib
import json
import os
import re
import sys
import time
import unicodedata

sys.path.insert(0, os.environ.get("BIOOS_PYLIB_OFF", r"C:\Gry\BioOS-eval\pylib_off"))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import pyarrow.parquet as pq  # noqa: E402
import sources_config as cfg  # noqa: E402

ALGORITHM_VERSION = 1
COUNTRY = "en:poland"
DEFAULT_PARQUET = os.path.join(cfg.ROOT, "off", "food.parquet")

# nutriments OFF (klucz "name" w liscie struktur) -> kolumna wyjsciowa; wartosci z pola "100g" (jednostka OFF: g/100 g, kcal i kJ osobno)
MACRO = {"energy-kcal": "energy-kcal_100g", "energy-kj": "energy-kj_100g", "proteins": "proteins_100g", "fat": "fat_100g",
         "carbohydrates": "carbohydrates_100g", "saturated-fat": "saturated-fat_100g", "sugars": "sugars_100g", "fiber": "fiber_100g",
         "salt": "salt_100g", "sodium": "sodium_100g", "alcohol": "alcohol_100g"}
MICRO = {"calcium": "calcium_100g", "iron": "iron_100g", "magnesium": "magnesium_100g", "potassium": "potassium_100g", "zinc": "zinc_100g",
         "phosphorus": "phosphorus_100g", "vitamin-d": "vitamin-d_100g", "vitamin-b12": "vitamin-b12_100g", "vitamin-c": "vitamin-c_100g",
         "vitamin-e": "vitamin-e_100g", "vitamin-b9": "vitamin-b9_100g"}   # g/100 g (jednostka OFF); aplikacja jeszcze ich nie czyta
OUT_COLS = ["code", "product_name", "brands", "countries_tags",
            "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g", "fiber_100g", "sugars_100g", "salt_100g", "sodium_100g",
            "energy-kj_100g", "saturated-fat_100g", "alcohol_100g",
            "quantity", "product_quantity", "serving_size", "serving_quantity", "nutrition_data_per",
            "categories_tags", "generic_name", "unique_scans_n", "completeness", "last_modified_t", "quality", "flags"] + list(MICRO.values())
READ_COLS = ["code", "lang", "product_name", "generic_name", "brands", "quantity", "product_quantity", "product_quantity_unit", "categories_tags",
             "nutriments", "serving_size", "serving_quantity", "nutrition_data_per", "completeness", "unique_scans_n", "states_tags",
             "data_quality_errors_tags", "last_modified_t"]

# zakresy per kategoria: (tag kategorii OFF, min kcal, max kcal) na 100 g/100 ml — kategoria = ktorykolwiek tag z listy; zwiazane z przyczyna "zakres kategorii"
CATEGORY_RANGES = [
    # woda: tag en:waters obejmuje tez wody smakowe z cukrem (np. 20 kcal/100 ml), stad 25; "en:teas" POMINIETE: herbata sucha liczona na 100 g
    # (matcha 383 kcal) vs napar na 100 ml — kategoria nie rozroznia podstawy, wiec zakres dawalby fałszywe alarmy.
    ("en:waters", 0, 25), ("en:carbonated-drinks", 0, 70), ("en:sodas", 0, 70), ("en:energy-drinks", 0, 70),
    ("en:vegetable-oils", 700, 905), ("en:olive-oils", 700, 905), ("en:sugars", 300, 420),
    ("en:fruit-juices", 0, 80), ("en:coffees", 0, 600),
]

# Zaokraglenia na etykietach (np. olej: 100 g tluszczu + 0,5 g bialka + 0,5 g weglowodanow = 101 g; olej slonecznikowy 901 kcal) — margines jak w poprzednim
# skrypcie OFF (build_off_pl.py: suma <= 102 g, kcal <= 900 + zaokraglenie). Zgodnosc energii pilnuje osobno kontrola 4B+9T+4W (tolerancja 20%).
OFF_MACRO_SUM_MAX = 102.0
OFF_KCAL_MAX = 905.0


def valid_ean(code):
    if not code.isdigit() or len(code) not in (8, 12, 13):
        return False
    d = [int(c) for c in code]
    s = sum(x * (3 if i % 2 == 0 else 1) for i, x in enumerate(reversed(d[:-1])))
    return (10 - s % 10) % 10 == d[-1]


def fnum(v):
    try:
        if v is None:
            return None
        x = float(v)
        return x if x == x and abs(x) != float("inf") else None
    except (TypeError, ValueError):
        return None


def fmt(x):
    return "" if x is None else ("%.4f" % x).rstrip("0").rstrip(".")


def norm_key(s):
    s = unicodedata.normalize("NFKD", (s or "").lower())
    return re.sub(r"[^a-z0-9]+", "", "".join(c for c in s if not unicodedata.combining(c)))


def pick_name(names, lang):
    """Nazwa produktu z listy {lang,text}: pl, potem 'main' (jezyk glowny produktu, jesli to pl), potem en, potem dowolna."""
    if not names:
        return "", ""
    by = {}
    for e in names:
        t = (e.get("text") or "").strip()
        if t:
            by.setdefault(e.get("lang"), t)
    if "pl" in by:
        return by["pl"], "pl"
    if "main" in by and lang == "pl":
        return by["main"], "pl"
    for k in ("en", "main"):
        if k in by:
            return by[k], k
    k = next(iter(by), None)
    return (by[k], k) if k else ("", "")


def nutr(nlist):
    """name -> (100g, prepared_100g) z listy struktur nutriments."""
    out = {}
    for e in nlist or []:
        out[e.get("name")] = (fnum(e.get("100g")), fnum(e.get("prepared_100g")))
    return out


def energy_check(kcal, p, f, c, fiber, alcohol):
    """(oczekiwane kcal, zgodne?) wg 4B + 9T + 4W + 2*blonnik + 7*alkohol; tolerancja jak w sources_config."""
    calc = 4 * p + 9 * f + 4 * c + 2 * (fiber or 0) + 7 * (alcohol or 0)
    return calc, abs(kcal - calc) <= max(cfg.KCAL_TOLERANCE_REL * calc, cfg.KCAL_TOLERANCE_ABS)


def evaluate(r):
    """Zwraca (status, powod, rekord_wyjsciowy|None). status: OK | INCONSISTENT | REJECT."""
    code = (r.get("code") or "").strip()
    name, nlang = pick_name(r.get("product_name"), r.get("lang"))
    if not name:
        gn, _ = pick_name(r.get("generic_name"), r.get("lang"))
        name = gn
    flags = []
    if not valid_ean(code):
        return "REJECT", "niepoprawny EAN", None
    if len(name) < 2:
        return "REJECT", "brak nazwy", None
    if nlang not in ("pl", ""):
        flags.append("name_lang_" + str(nlang))
    n = nutr(r.get("nutriments"))
    g = lambda k: (n.get(k) or (None, None))[0]
    kcal, kj = g("energy-kcal"), g("energy-kj")
    p, f, c = g("proteins"), g("fat"), g("carbohydrates")
    if kcal is None and kj is not None:
        kcal = kj / 4.184
        flags.append("kcal_from_kj")
    macros_100 = [kcal, p, f, c]
    if any(v is None for v in macros_100):
        prepared_only = any((n.get(k) or (None, None))[1] is not None for k in ("energy-kcal", "energy-kj", "proteins", "fat", "carbohydrates"))
        return "REJECT", ("tylko wartosci po przygotowaniu (prepared)" if prepared_only else "brak makro (kcal/bialko/tluszcz/weglowodany)"), None
    fiber, sugars, sat, alc = g("fiber"), g("sugars"), g("saturated-fat"), g("alcohol")
    salt, sodium = g("salt"), g("sodium")
    if salt is None and sodium is not None:
        salt = sodium * 2.5
        flags.append("salt_from_sodium")
    if sodium is None and salt is not None:
        sodium = salt / 2.5
        flags.append("sodium_from_salt")
    # --- zakresy bezwzglednie (nierealne wartosci => odrzucenie)
    if any(v < 0 for v in macros_100) or kcal > OFF_KCAL_MAX or any(v > 100 for v in (p, f, c)) or p + f + c > OFF_MACRO_SUM_MAX:
        return "REJECT", "wartosci ujemne/nierealne (kcal>%d, makro>100 g albo suma makro>%d g)" % (OFF_KCAL_MAX, OFF_MACRO_SUM_MAX), None
    problems = []
    calc, ok = energy_check(kcal, p, f, c, fiber, alc)
    if not ok:
        problems.append("kcal %.0f vs wyliczone %.0f (4B+9T+4W+2bl)" % (kcal, calc))
    if kj is not None and "kcal_from_kj" not in flags and abs(kj - 4.184 * kcal) > max(0.10 * kj, 20):
        problems.append("kJ %.0f niezgodne z kcal %.0f" % (kj, kcal))
    if fiber is not None and fiber > c + 0.5 and c < 100:  # blonnik wiekszy niz weglowodany ogolem (EU: dopuszczalne, ale podejrzane) — tylko flaga
        flags.append("fiber_gt_carbs")
    if sugars is not None and sugars > c + 0.5:
        problems.append("cukry %.1f > weglowodany %.1f" % (sugars, c))
    if sat is not None and sat > f + 0.5:
        problems.append("nasycone %.1f > tluszcz %.1f" % (sat, f))
    cats = set(r.get("categories_tags") or [])
    for tag, lo, hi in CATEGORY_RANGES:
        if tag in cats and not (lo <= kcal <= hi):
            problems.append("kcal %.0f poza zakresem kategorii %s (%d-%d)" % (kcal, tag, lo, hi))
            break
    errs = [t for t in (r.get("data_quality_errors_tags") or []) if "nutrition" in t or "energy" in t or "carbohydrates" in t or "fat" in t or "sugars" in t]
    if errs:
        flags.append("off_dq:" + "|".join(e.replace("en:", "") for e in errs[:3]))
    states = r.get("states_tags") or []
    flags.append("nutrition_completed" if "en:nutrition-facts-completed" in states else "nutrition_not_completed")
    brand = (r.get("brands") or "").split(",")[0].strip()
    row = {
        "code": code, "product_name": name, "brands": brand, "countries_tags": COUNTRY,
        "energy-kcal_100g": fmt(kcal), "proteins_100g": fmt(p), "fat_100g": fmt(f), "carbohydrates_100g": fmt(c),
        "fiber_100g": fmt(fiber), "sugars_100g": fmt(sugars), "salt_100g": fmt(salt), "sodium_100g": fmt(sodium),
        "energy-kj_100g": fmt(kj), "saturated-fat_100g": fmt(sat), "alcohol_100g": fmt(alc),
        "quantity": r.get("quantity") or "", "product_quantity": r.get("product_quantity") or "",
        "serving_size": r.get("serving_size") or "", "serving_quantity": r.get("serving_quantity") or "",
        "nutrition_data_per": r.get("nutrition_data_per") or "",
        "categories_tags": ",".join(r.get("categories_tags") or []), "generic_name": pick_name(r.get("generic_name"), r.get("lang"))[0],
        "unique_scans_n": str(int(r.get("unique_scans_n") or 0)), "completeness": fmt(fnum(r.get("completeness"))),
        "last_modified_t": str(int(r.get("last_modified_t") or 0)), "flags": ",".join(flags),
    }
    for k, col in MICRO.items():
        row[col] = fmt(g(k))
    row = {k: v.replace("\t", " ").replace("\n", " ") for k, v in row.items()}
    row["quality"] = "inconsistent" if problems else ("dq" if errs else "ok")
    if problems:
        return "INCONSISTENT", "; ".join(problems), row
    return "OK", "", row


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(8 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--parquet", default=DEFAULT_PARQUET)
    ap.add_argument("--out-dir", default=os.path.join("tools", "out"))
    ap.add_argument("--snapshot-date", default="", help="data zrzutu (RRRR-MM-DD) — z lastModified datasetu HF; domyslnie data modyfikacji pliku")
    ap.add_argument("--hf-commit", default="", help="hash commita datasetu HF (naglowek X-Repo-Commit)")
    ap.add_argument("--limit-groups", type=int, default=0, help="tylko test: przetworz N pierwszych grup wierszy")
    a = ap.parse_args()
    if not os.path.exists(a.parquet):
        sys.exit("Brak pliku %s — pobierz zrzut (patrz naglowek skryptu)." % a.parquet)
    t0 = time.time()
    pf = pq.ParquetFile(a.parquet)
    schema_names = set(pf.schema_arrow.names)
    missing = [c for c in READ_COLS + ["countries_tags"] if c not in schema_names]
    if missing:
        sys.exit("Schemat Parquet inny niz oczekiwany, brak kolumn: %s" % ", ".join(missing))
    ng = pf.num_row_groups
    print("Parquet: %s wierszy, %d grup, %.2f GB" % (format(pf.metadata.num_rows, ","), ng, os.path.getsize(a.parquet) / 1e9), flush=True)

    status_counts = {"OK": 0, "INCONSISTENT": 0, "REJECT": 0}
    reasons = {}
    examples = {}
    best = {}          # klucz dedup -> (score, wiersz)
    inconsistent, rejected = [], []
    pl_total = rows = 0
    for gi in range(ng if not a.limit_groups else min(ng, a.limit_groups)):
        ct = pf.read_row_group(gi, columns=["countries_tags"]).column("countries_tags").to_pylist()
        rows += len(ct)
        idx = [i for i, t in enumerate(ct) if t and COUNTRY in t]
        if idx:
            tbl = pf.read_row_group(gi, columns=READ_COLS + ["countries_tags"]).take(idx)
            for r in tbl.to_pylist():
                pl_total += 1
                st, why, row = evaluate(r)
                status_counts[st] += 1
                key = why.split(" kcal ")[0] if st == "OK" else why
                short = re.sub(r"[-+]?\d+(\.\d+)?", "#", why)[:90] if st != "OK" else ""
                if st != "OK":
                    reasons[(st, short)] = reasons.get((st, short), 0) + 1
                    ex = examples.setdefault((st, short), [])
                    if len(ex) < 5:
                        ex.append((r.get("code"), pick_name(r.get("product_name"), r.get("lang"))[0][:50], why[:140]))
                if st == "REJECT":
                    rejected.append((why, r.get("code") or "", pick_name(r.get("product_name"), r.get("lang"))[0], (r.get("brands") or "").split(",")[0]))
                elif st == "INCONSISTENT":
                    row["flags"] = (row["flags"] + "," if row["flags"] else "") + "inconsistent:" + why.replace(",", ";")
                    inconsistent.append(row)
                else:
                    dk = (norm_key(row["brands"]), norm_key(row["product_name"]), norm_key(row["product_quantity"] or row["quantity"]))
                    score = (int(row["unique_scans_n"]), float(row["completeness"] or 0), sum(1 for k in ("fiber_100g", "sugars_100g", "salt_100g") if row[k]))
                    cur = best.get(dk)
                    if cur is None or score > cur[0]:
                        best[dk] = (score, row)
                        if cur is not None:
                            reasons[("DUP", "duplikat (marka, nazwa, gramatura) — zastapiony lepszym")] = reasons.get(("DUP", "duplikat (marka, nazwa, gramatura) — zastapiony lepszym"), 0) + 1
                    else:
                        reasons[("DUP", "duplikat (marka, nazwa, gramatura) — zastapiony lepszym")] = reasons.get(("DUP", "duplikat (marka, nazwa, gramatura) — zastapiony lepszym"), 0) + 1
        if (gi + 1) % 5 == 0 or gi + 1 == ng:
            print("  grupa %d/%d, wierszy %s, PL %d (OK %d, niespojne %d, odrzucone %d), %.0f s" % (
                gi + 1, ng, format(rows, ","), pl_total, status_counts["OK"], status_counts["INCONSISTENT"], status_counts["REJECT"], time.time() - t0), flush=True)

    kept = sorted((v[1] for v in best.values()), key=lambda r: (-int(r["unique_scans_n"]), r["code"]))
    os.makedirs(a.out_dir, exist_ok=True)

    def write_tsv_gz(path, items, meta_line=""):
        with gzip.open(path, "wt", encoding="utf-8", newline="\n", compresslevel=9) as w:
            if meta_line:
                w.write(meta_line + "\n")          # wiersz komentarza "#..." przed naglowkiem (aplikacja czyta metadane)
            w.write("\t".join(OUT_COLS) + "\n")
            for r in items:
                w.write("\t".join(r[c] for c in OUT_COLS) + "\n")

    p_main = os.path.join(a.out_dir, "off_pl_v3.tsv.gz")
    p_rej = os.path.join(a.out_dir, "off_pl_v3_rejected.tsv")
    sha = sha256_file(a.parquet)
    snap = a.snapshot_date or time.strftime("%Y-%m-%d", time.localtime(os.path.getmtime(a.parquet)))
    n_dq = sum(1 for r in kept if r["quality"] == "dq")
    meta_line = "#bioos-off-pl	" + "	".join("%s=%s" % kv for kv in [
        ("format", 3), ("snapshot_date", snap), ("hf_commit", a.hf_commit), ("parquet_sha256", sha[:16]), ("products_ok", len(kept) - n_dq),
        ("products_dq", n_dq), ("products_inconsistent", len(inconsistent)), ("rejected", status_counts["REJECT"]), ("pl_total", pl_total)])
    # JEDEN plik: produkty OK (quality=ok), z flaga jakosci OFF (dq) i niespojne (inconsistent) — aplikacja nie uznaje dq/inconsistent za "pewne"
    write_tsv_gz(p_main, kept + inconsistent, meta_line)
    with open(p_rej, "w", encoding="utf-8", newline="\n") as w:
        w.write("przyczyna\tcode\tproduct_name\tbrands\n")
        for r in rejected:
            w.write("\t".join(x.replace("\t", " ") for x in r) + "\n")

    dup = sum(n for (s, _), n in reasons.items() if s == "DUP")
    meta = {
        "algorithm_version": ALGORITHM_VERSION, "source": "Open Food Facts, Hugging Face openfoodfacts/product-database, food.parquet",
        "snapshot_date": snap, "hf_commit": a.hf_commit, "parquet_sha256": sha, "parquet_bytes": os.path.getsize(a.parquet),
        "rows_total": rows, "pl_total": pl_total, "pl_ok_before_dedup": status_counts["OK"], "pl_inconsistent": status_counts["INCONSISTENT"],
        "pl_rejected": status_counts["REJECT"], "duplicates_removed": dup, "products_in_file": len(kept) + len(inconsistent), "products_quality_ok": len(kept) - n_dq, "products_quality_dq": n_dq,
        "validation": {"kcal_tolerance_rel": cfg.KCAL_TOLERANCE_REL, "kcal_tolerance_abs": cfg.KCAL_TOLERANCE_ABS, "macro_sum_max": OFF_MACRO_SUM_MAX, "kcal_max": OFF_KCAL_MAX,
                       "category_ranges": CATEGORY_RANGES},
        "license": "ODbL (database), DbCL (contents)",
        "attribution": "Contains information from Open Food Facts, made available under the Open Database License (ODbL); contents under the Database Contents License (DbCL).",
        "reasons": {"%s: %s" % k: v for k, v in sorted(reasons.items(), key=lambda t: -t[1])},
        "built_at": time.strftime("%Y-%m-%d %H:%M:%S"), "build_seconds": round(time.time() - t0),
    }
    with open(os.path.join(a.out_dir, "off_pl_v3.meta.json"), "w", encoding="utf-8") as w:
        json.dump(meta, w, ensure_ascii=False, indent=2)
    lines = ["Open Food Facts PL v3 — raport budowy", "zrzut: %s (commit HF %s), SHA-256 %s" % (snap, a.hf_commit or "?", sha),
             "wierszy w zrzucie: %s, produktow PL (countries_tags zawiera %s): %d" % (format(rows, ","), COUNTRY, pl_total),
             "OK (przed dedup): %d, niespojne: %d, odrzucone: %d, duplikaty usuniete: %d, w pliku: %d" % (status_counts["OK"], status_counts["INCONSISTENT"], status_counts["REJECT"], dup, len(kept)), ""]
    for (st, short), n in sorted(reasons.items(), key=lambda t: -t[1]):
        lines.append("[%s] %6d  %s" % (st, n, short))
        for ex in examples.get((st, short), []):
            lines.append("          %s | %s | %s" % ex)
    lines += ["", "quality=dq (flaga bledu jakosci OFF dla wartosci odzywczych; w pliku, poza 'pewnymi' i medianami): %d" % n_dq,
              "Plik (ok + dq + niespojne): %s (%.2f MB)" % (p_main, os.path.getsize(p_main) / 1e6)]
    with open(os.path.join(a.out_dir, "off_pl_v3_report.txt"), "w", encoding="utf-8") as w:
        w.write("\n".join(lines) + "\n")
    print("\n".join(lines))
    print("Czas: %.0f s" % (time.time() - t0))


if __name__ == "__main__":
    main()
