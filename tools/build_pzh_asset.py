"""Wczytywacz PZH (tabele wartosci odzywczej) — WYLACZONY: uzytkownik nie ma na razie pliku. Konfiguracja sciezki w jednym miejscu: tools/sources_config.py (PZH_PATH).

Dodanie PZH w przyszlosci = ustawienie PZH_PATH, dopisanie parsera po obejrzeniu pliku, osobny pomiar na zbiorze kontrolnym 4 z nowych przepisow (zbior 3 zostaje bez zmian).
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sources_config as C

if not C.PZH_PATH or not os.path.exists(C.PZH_PATH):
    print("PZH: wczytywacz wylaczony (PZH_PATH nie ustawiony / brak pliku). Nic nie zbudowano.")
    sys.exit(0)
print("PZH: sciezka ustawiona, ale parser nie zostal jeszcze napisany. Nic nie zbudowano.")
sys.exit(1)
