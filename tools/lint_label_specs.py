"""Lint specyfikacji etykiet zbioru kontrolnego: ZAKAZ wykluczen slow (not_en / not_pl) — etykieta ma byc jawna lista ID.
Uzycie: python -I tools/lint_label_specs.py <folder ze specyfikacjami, np. C:\Gry\BioOS-eval\zbior3>
Kod wyjscia 1, gdy jakakolwiek Spec ma niepuste wykluczenie."""
import sys, importlib, os
folder = sys.argv[1]
sys.path.insert(0, folder)
import labels_gen
bad = []
orig = labels_gen.Spec.__init__
def wrapped(self, *a, **k):
    orig(self, *a, **k)
    if self.raw[2] or self.raw[3]: bad.append(self.raw)
labels_gen.Spec.__init__ = wrapped
import re
mods = sorted(f[:-3] for f in os.listdir(folder) if re.match(r"labels\d*_(spec\d*|rows)\.py$", f))
for m in mods:
    importlib.import_module(m)
print("Przeskanowane moduły:", ", ".join(mods))
for b in bad: print("WYKLUCZENIE SLOW:", b[2:4])
print("Specyfikacji z wykluczeniami: %d" % len(bad)); sys.exit(1 if bad else 0)
