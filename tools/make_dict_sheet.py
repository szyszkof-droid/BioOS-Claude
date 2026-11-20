"""Arkusz kontrolny slownika: N NOWYCH losowych wierszy (bez tych z poprzedniego arkusza), jedno zdanie po polsku, odpowiedz TAK/NIE.
Uzycie: python -I -X utf8 tools/make_dict_sheet.py <poprzedni_arkusz.tsv> <wyjscie.tsv> [seed=20261123] [n=25]. Seed zapisany w CLAUDE.md."""
import io, random, sys
prev = {l.split("\t")[1].split(" | ")[0] for l in io.open(sys.argv[1], encoding="utf-8").read().splitlines()[1:] if l.count("\t") > 3}
seed = int(sys.argv[3]) if len(sys.argv) > 3 else 20261123; n = int(sys.argv[4]) if len(sys.argv) > 4 else 25
rows = []
for l in io.open("app/src/main/assets/ingredient_dict.tsv", encoding="utf-8"):
    if l.startswith("#") or not l.strip(): continue
    c = l.rstrip("\n").split("\t")
    if len(c) < 6 or c[6:7] == ["1"]: continue
    pl = c[1].split("|")
    if pl[0] in prev: continue
    rows.append(c)
smp = random.Random(seed).sample(rows, n)
with io.open(sys.argv[2], "w", encoding="utf-8", newline="\n") as w:
    w.write("nr\tzdanie\todpowiedz(TAK/NIE)\tuwagi\n")
    for i, c in enumerate(smp, 1):
        pl = ", ".join(c[1].split("|")[:3]); en = c[2].split("|")[0]
        w.write("%d\tCzy „%s” (po ang. „%s”) to ten sam produkt co „%s” (źródło: %s)?\t\t\n" % (i, pl, en, c[3], c[4]))
print("ok", len(rows), "kandydatow;", n, "wylosowano")
