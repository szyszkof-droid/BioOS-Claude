#!/usr/bin/env python3
"""
Buduje plik z polskimi produktami Open Food Facts do importu w aplikacji (Produkty -> "Polska baza spolecznosci" -> "Importuj z pliku").

Co robi:
  1. Pobiera oficjalny eksport CSV.gz (ok. 1,5 GB) STRUMIENIOWO — bez zapisywania go na dysku i bez rozpakowywania calosci.
  2. Zostawia produkty sprzedawane w Polsce (countries_tags zawiera en:poland) z KOMPLETNYMI wartosciami: kcal, bialko, tluszcz, weglowodany
     (blonnik, cukry, sol, sod opcjonalne), z poprawnym EAN (8/12/13 cyfr, suma kontrolna) i wartosciami w rozsadnych zakresach (jak w aplikacji).
  3. Usuwa duplikaty po EAN (zostaje wpis z wiekszia liczba skanow, potem z kompletniejszymi danymi).
  4. Zapisuje TSV (gzip) z kolumnami czytanymi po NAZWACH przez aplikacje (OffPlParser): code, product_name, brands, countries_tags,
     energy-kcal_100g, proteins_100g, fat_100g, carbohydrates_100g, fiber_100g, sugars_100g, salt_100g, sodium_100g.

Wymagania: Python 3.8+ (tylko biblioteka standardowa — nic nie trzeba instalowac).
Uzycie:   python tools/build_off_pl.py [--out tools/out/off_pl.tsv.gz] [--max-mb 20] [--top N] [--source URL_lub_sciezka]
Licencja danych: Open Food Facts (openfoodfacts.org), baza ODbL, zawartosc CC BY-SA — zachowaj atrybucje.
"""
import argparse
import codecs
import csv
import gzip
import os
import sys
import time
import urllib.request
import zlib

URL = "https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz"
UA = "BioOS-tools/1.0 (personal use; com.bioos.platform)"
OUT_COLS = ["code", "product_name", "brands", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g",
            "carbohydrates_100g", "fiber_100g", "sugars_100g", "salt_100g", "sodium_100g"]
REQUIRED = ["code", "product_name", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g"]
MAX_KCAL = 900.0


def valid_ean(code: str) -> bool:
    if not code.isdigit() or len(code) not in (8, 12, 13):
        return False
    d = [int(c) for c in code]
    s = sum(x * (3 if i % 2 == 0 else 1) for i, x in enumerate(reversed(d[:-1])))
    return (10 - s % 10) % 10 == d[-1]


def num(s):
    try:
        v = float(s.replace(",", "."))
        return v if v == v and abs(v) != float("inf") else None
    except ValueError:
        return None


def clean_opt(s):
    """Pola opcjonalne: poza zakresem 0..100 g (np. ujemne bledy zaokraglen w OFF) zostaja puste — nie zgadujemy."""
    v = num(s)
    return "" if v is None or v < 0 or v > 100 else ("%.3f" % v).rstrip("0").rstrip(".")


# spojnosc energii z makroskladnikami (te same progi co QualityParams w aplikacji): |kcal - (4B + 4W + 9T)| <= max(PCT * obliczone, ABS)
ATWATER_PCT = 0.30
ATWATER_ABS_KCAL = 40.0


def atwater_consistent(kcal, p, f, c):
    calc = 4 * p + 4 * c + 9 * f
    return abs(kcal - calc) <= max(ATWATER_PCT * calc, ATWATER_ABS_KCAL)


def nutrition_problem(kcal, p, f, c):
    """Przyczyna odrzucenia wartosci odzywczych (None = w porzadku)."""
    if None in (kcal, p, f, c):
        return "brak wartosci (kcal/bialko/tluszcz/weglowodany)"
    if not (0 <= kcal <= MAX_KCAL) or any(not (0 <= x <= 100) for x in (p, f, c)) or p + f + c > 102.0:
        return "wartosci poza zakresem"
    if not atwater_consistent(kcal, p, f, c):
        return "kcal niespojne z makro (4B+4W+9T)"
    return None


def ok_nutrition(kcal, p, f, c):
    return nutrition_problem(kcal, p, f, c) is None


class Stream:
    """Strumien bajtow z HTTP (albo pliku lokalnego) z licznikiem postepu."""
    def __init__(self, src):
        if src.startswith("http"):
            req = urllib.request.Request(src, headers={"User-Agent": UA})
            self.f = urllib.request.urlopen(req, timeout=60)
            self.total = int(self.f.headers.get("Content-Length") or 0)
        else:
            self.f = open(src, "rb")
            self.total = os.path.getsize(src)
        self.read_bytes = 0

    def chunks(self, size=1 << 20):
        while True:
            b = self.f.read(size)
            if not b:
                return
            self.read_bytes += len(b)
            yield b


def lines(stream):
    """Linie tekstu z gzip w locie (bez rozpakowywania calosci)."""
    dec = zlib.decompressobj(16 + zlib.MAX_WBITS)
    utf8 = codecs.getincrementaldecoder("utf-8")(errors="replace")
    buf = ""
    for chunk in stream.chunks():
        data = dec.decompress(chunk)
        while dec.unused_data:                       # kolejny człon gzip (rzadko)
            rest = dec.unused_data
            dec = zlib.decompressobj(16 + zlib.MAX_WBITS)
            data += dec.decompress(rest)
        buf += utf8.decode(data)
        parts = buf.split("\n")
        buf = parts.pop()
        for p in parts:
            yield p.rstrip("\r")
    if buf:
        yield buf


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", default=os.path.join("tools", "out", "off_pl.tsv.gz"))
    ap.add_argument("--max-mb", type=float, default=20.0, help="docelowy maks. rozmiar pliku wynikowego (MB)")
    ap.add_argument("--top", type=int, default=0, help="zawez do N najczesciej skanowanych produktow (0 = wszystkie)")
    ap.add_argument("--source", default=URL, help="URL eksportu albo sciezka do pobranego pliku .csv.gz")
    ap.add_argument("--rejected", default="", help="opcjonalnie: zapisz odrzucone wpisy (z przyczyna) do tego pliku .tsv do przegladu")
    a = ap.parse_args()

    st = Stream(a.source)
    print(f"Zrodlo: {a.source}  rozmiar: {st.total / 1e9:.2f} GB", flush=True)
    t0 = time.time()
    header = None
    idx = {}
    best = {}                                        # EAN -> (scans, kompletnosc, wiersz)
    rows = other = incomplete = dup = 0
    reasons = {}                                       # przyczyna odrzucenia -> liczba wpisow (tylko produkty z Polski)
    rejected = []                                      # (przyczyna, kod, nazwa, marka, kcal, B, T, W) — do przegladu
    for line in lines(st):
        if not line:
            continue
        f = line.split("\t")
        if header is None:
            header = f
            idx = {n: i for i, n in enumerate(header)}
            miss = [c for c in REQUIRED if c not in idx]
            if miss:
                sys.exit("To nie jest eksport Open Food Facts (brak kolumn: %s)" % ", ".join(miss))
            continue
        rows += 1
        if rows % 200000 == 0:
            pct = (st.read_bytes / st.total * 100) if st.total else 0
            print(f"  {rows:>9} wierszy, {pct:5.1f}% pliku, zachowano {len(best)}, {time.time() - t0:5.0f} s", flush=True)

        def col(n):
            i = idx.get(n)
            return f[i].strip() if i is not None and i < len(f) else ""

        if "en:poland" not in col("countries_tags").split(","):
            other += 1
            continue
        code = col("code")
        name = col("product_name").replace("\t", " ")
        kcal, p, fat, c = num(col("energy-kcal_100g")), num(col("proteins_100g")), num(col("fat_100g")), num(col("carbohydrates_100g"))
        why = None
        if not valid_ean(code):
            why = "niepoprawny EAN"
        elif len(name) < 2:
            why = "brak nazwy"
        else:
            why = nutrition_problem(kcal, p, fat, c)
        if why:
            incomplete += 1
            reasons[why] = reasons.get(why, 0) + 1
            if a.rejected and len(rejected) < 200000:
                rejected.append((why, code, name, col("brands").split(",")[0].strip(), col("energy-kcal_100g"), col("proteins_100g"), col("fat_100g"), col("carbohydrates_100g")))
            continue
        opt = [clean_opt(col(n)) for n in ("fiber_100g", "sugars_100g", "salt_100g", "sodium_100g")]
        brand = col("brands").split(",")[0].strip().replace("\t", " ")
        row = [code, name, brand, "en:poland", col("energy-kcal_100g"), col("proteins_100g"), col("fat_100g"), col("carbohydrates_100g")] + opt
        scans = int(num(col("unique_scans_n")) or 0)
        key = (scans, sum(1 for x in opt if x), bool(brand))
        if code in best:
            dup += 1
            if key <= best[code][0]:
                continue
        best[code] = (key, row)

    items = sorted(best.values(), key=lambda t: t[0], reverse=True)
    if a.top:
        items = items[: a.top]
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)

    def write(subset):
        with gzip.open(a.out, "wt", encoding="utf-8", newline="\n", compresslevel=9) as w:
            w.write("\t".join(OUT_COLS) + "\n")
            for _, r in subset:
                w.write("\t".join(r) + "\n")
        return os.path.getsize(a.out)

    size = write(items)
    limit = a.max_mb * 1024 * 1024
    if size > limit:                                  # zawezenie: najczesciej skanowane produkty, az plik zmiesci sie w limicie
        lo, hi = 1, len(items)
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if write(items[:mid]) <= limit:
                lo = mid
            else:
                hi = mid - 1
        items = items[:lo]
        size = write(items)
        print(f"UWAGA: plik przekraczal {a.max_mb} MB — zawezono do {len(items)} najczesciej skanowanych produktow.")

    print("\n=== PODSUMOWANIE ===")
    print(f"Przeczytano wierszy:           {rows}")
    print(f"Spoza Polski (pominiete):      {other}")
    print(f"Niekompletne/bledne (pomin.):  {incomplete}")
    for why, n in sorted(reasons.items(), key=lambda t: -t[1]):
        print(f"    - {why}: {n}")
    if a.rejected:
        with open(a.rejected, "w", encoding="utf-8", newline="\n") as w:
            w.write("przyczyna\tcode\tproduct_name\tbrands\tkcal\tbialko\ttluszcz\tweglowodany\n")
            for r in rejected:
                w.write("\t".join(x.replace("\t", " ") for x in r) + "\n")
        print(f"Odrzucone (do przegladu):      {a.rejected}")
    print(f"Duplikaty EAN (pomin.):        {dup}")
    print(f"Produktow w pliku wynikowym:   {len(items)}")
    print(f"Plik: {os.path.abspath(a.out)}  ({size / 1e6:.2f} MB)")
    print(f"Czas: {time.time() - t0:.0f} s")


if __name__ == "__main__":
    main()
