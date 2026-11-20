#!/usr/bin/env python3
"""
Buduje zamknięty leksykon kulinarny PL (forma -> lemat) dla aplikacji z PoliMorf/Morfologik (BSD 2-clause, Marcin Miłkowski 2016; patrz app/src/main/assets/LEXICON_NOTICE.txt).

Wejście:
  --dump       TSV „forma<TAB>lemat<TAB>znaczniki” (zrzut słownika Morfologik: tools/lexicon/Dump.java, patrz README w tym folderze)
  --products   plik bazy PL (off_pl*.tsv.gz z tools/build_off_pl.py) — słowa z nazw produktów
  --extra      tools/lexicon/culinary_extra.txt — własna lista kulinarna
  --extra2     dodatkowe listy słów (ogólne słownictwo kuchenne, czasowniki kuchenne) — można podać wiele razy
  --words-extra lista znanych słów bez odmiany (zapożyczenia: mascarpone, amaretto…) — trafia tylko do pliku znanych słów
  --out-words  plik znanych słów (słowa z nazw produktów + listy własne), do bezpiecznej odmiany spoza leksykonu
  --usda       (opcjonalnie) UsdaImport.kt — polskie nazwy bazy startowej
Wyjście: app/src/main/assets/lexicon_pl.tsv (forma<TAB>lemat<TAB>s|a: s = rzeczownik, a = przymiotnik/imiesłów; UWAGA: assety .gz są przez AGP rozpakowywane i tracą rozszerzenie — dlatego zwykły tekst; APK i tak kompresuje) (forma<TAB>lemat; formy i lematy małymi literami; tylko rzeczowniki, przymiotniki, imiesłowy).
Do pliku trafiają WSZYSTKIE formy tych lematów, które mają jakąkolwiek formę w słownictwie wejściowym.
Uzycie: python tools/build_lexicon.py --dump polimorf_dump.tsv --products tools/out/off_pl_v2.tsv.gz --extra tools/lexicon/culinary_extra.txt --out app/src/main/assets/lexicon_pl.tsv
"""
import argparse, collections, gzip, io, re, sys

KEEP_POS = {"subst", "adj", "ppas", "pact", "ger", "depr", "adja", "adjp"}
WORD = re.compile(r"[^\W\d_]{3,}", re.UNICODE)


def words(text):
    return {w.lower() for w in WORD.findall(text)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dump", required=True)
    ap.add_argument("--products", default="")
    ap.add_argument("--extra", default="")
    ap.add_argument("--usda", default="")
    ap.add_argument("--extra2", action="append", default=[])
    ap.add_argument("--words-extra", default="")
    ap.add_argument("--out-words", default="")
    ap.add_argument("--out", required=True)
    ap.add_argument("--min-freq", type=int, default=1, help="minimalna liczba wystąpień słowa w nazwach produktów")
    a = ap.parse_args()

    vocab = collections.Counter()
    if a.products:
        with gzip.open(a.products, "rt", encoding="utf-8") as f:
            next(f)
            for line in f:
                cols = line.split("\t")
                if len(cols) > 2:
                    for w in words(cols[1] + " " + cols[2]):
                        vocab[w] += 1
    for w in list(vocab):
        if vocab[w] < a.min_freq:
            del vocab[w]
    extra = set()
    if a.extra:
        for line in io.open(a.extra, encoding="utf-8"):
            if not line.startswith("#"):
                extra |= words(line)
    for fn in a.extra2:
        for line in io.open(fn, encoding="utf-8"):
            if not line.startswith("#"):
                extra |= words(line)
    loan = set()
    if a.words_extra:
        for line in io.open(a.words_extra, encoding="utf-8"):
            if not line.startswith("#"):
                loan |= words(line)
    if a.usda:
        extra |= words(io.open(a.usda, encoding="utf-8").read())
    need = set(vocab) | extra
    print(f"słownictwo wejściowe: {len(vocab)} słów z bazy PL (>= {a.min_freq}x) + {len(extra)} słów własnych/USDA = {len(need)}", file=sys.stderr)

    rows = []                                          # (forma, lemat) tylko wybrane części mowy
    lemma_of_need = set()
    with io.open(a.dump, encoding="utf-8") as f:
        for line in f:
            form, lemma, tags = line.rstrip("\n").split("\t")
            pos = {t.split(":")[0] for t in tags.split("+")}
            if not (pos & KEEP_POS) or not lemma.islower():
                continue
            fl = form.lower()
            rows.append((fl, lemma, "s" if any(t.startswith("subst") or t.startswith("ger") or t.startswith("depr") for t in tags.split("+")) else "a"))
            if fl in need or lemma in need:
                lemma_of_need.add(lemma)
    out = sorted({(f, l, p) for f, l, p in rows if l in lemma_of_need})
    with (gzip.open(a.out, "wt", encoding="utf-8", newline="\n", compresslevel=9) if a.out.endswith(".gz") else io.open(a.out, "w", encoding="utf-8", newline="\n")) as w:
        for f, l, p in out:
            w.write(f"{f}\t{l}\t{p}\n")
    import os
    if a.out_words:
        known_words = sorted(set(vocab) | extra | loan)
        with (gzip.open(a.out_words, "wt", encoding="utf-8", newline="\n", compresslevel=9) if a.out_words.endswith(".gz") else io.open(a.out_words, "w", encoding="utf-8", newline="\n")) as w:
            for x in known_words:
                w.write(x + "\n")
        print(f"znane słowa: {len(known_words)} -> {a.out_words}", file=sys.stderr)
    print(f"lematów: {len(lemma_of_need)}, par forma-lemat: {len(out)}, plik: {os.path.getsize(a.out) / 1e6:.2f} MB", file=sys.stderr)


if __name__ == "__main__":
    main()
