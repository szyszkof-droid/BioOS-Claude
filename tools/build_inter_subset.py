"""Podzbior czcionki Inter (SIL OFL 1.1) dla nowego interfejsu BioOS: zmienna (oś wagi 400-700), opsz przypiety do 14,
znaki: ASCII, Latin-1, Latin Extended-A (polskie ogonki), interpunkcja, strzalki, ×, €, cechy kern i tnum (cyfry tabelaryczne).

Zrodlo (poza repozytorium): C:\Gry\BioOS-eval\dane-zrodlowe\inter\Inter-var.ttf  (google/fonts, ofl/inter, SHA-256 29160a80...c559031)
Uzycie: python tools/build_inter_subset.py [zrodlo.ttf] -> app/src/main/res/font/inter_var.ttf oraz app/src/main/assets/INTER_OFL.txt
Wymaga: pip install fonttools brotli
"""
import os
import shutil
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
src = sys.argv[1] if len(sys.argv) > 1 else r"C:\Gry\BioOS-eval\dane-zrodlowe\inter\Inter-var.ttf"
ofl = os.path.join(os.path.dirname(src), "OFL.txt")
out = os.path.join(root, "app", "src", "main", "res", "font", "inter_var.ttf")
os.makedirs(os.path.dirname(out), exist_ok=True)

font = TTFont(src)
unicodes = list(range(0x20, 0x7F)) + list(range(0xA0, 0x100)) + list(range(0x100, 0x180)) + list(range(0x2010, 0x2028)) + [0x2030, 0x20AC, 0x2190, 0x2191, 0x2192, 0x2193, 0x2212, 0x25BE, 0x2605, 0x2713]
opts = subset.Options()
opts.layout_features = ["kern", "tnum", "case"]
opts.name_IDs = [0, 1, 2, 3, 4, 6, 13, 14]       # prawa autorskie i licencja zostają w pliku
opts.notdef_outline = True
opts.hinting = False
sub = subset.Subsetter(opts)
sub.populate(unicodes=unicodes)
sub.subset(font)
font = instancer.instantiateVariableFont(font, {"opsz": 14, "wght": (400, 700)})   # po przycięciu: mniej glifów do przeliczenia
font.save(out)
os.makedirs(os.path.join(root, "app", "src", "main", "assets"), exist_ok=True)
if os.path.exists(ofl):
    shutil.copyfile(ofl, os.path.join(root, "app", "src", "main", "assets", "INTER_OFL.txt"))
print(out, os.path.getsize(out), "bajtow")
