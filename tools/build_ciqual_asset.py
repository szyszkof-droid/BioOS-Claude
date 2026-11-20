"""Wczytywacz CIQUAL 2020 (ANSES, Licence Ouverte / fr-lo; https://ciqual.anses.fr/, data.gouv.fr) — NIEAKTYWNY do czasu pobrania pliku.

Stan 2026-11-20: serwer ANSES odpowiadal HTTP 503 („Maintenance en cours”) przy czterech probach pobrania XML_2020_07_07.zip. Sciezka w tools/sources_config.py (CIQUAL_XML_ZIP).
Gdy plik pojawi sie na dysku, parser zostanie dopisany PO obejrzeniu rzeczywistej struktury XML (nie zgadujemy schematu); walidacja rekordow i format assetu bez zmian wzgledem build_matvare_asset.py.
"""
import os, sys, zipfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sources_config as C

if not (os.path.exists(C.CIQUAL_XML_ZIP) and zipfile.is_zipfile(C.CIQUAL_XML_ZIP)):
    print("CIQUAL: plik zrodlowy nie pobrany albo nie jest poprawnym zip-em (%s) — wczytywacz wylaczony, nic nie zbudowano." % C.CIQUAL_XML_ZIP)
    sys.exit(0)
print("CIQUAL: plik jest, ale parser nie zostal jeszcze napisany (potrzebna weryfikacja struktury XML). Nic nie zbudowano.")
sys.exit(1)
