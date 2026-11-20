"""Jedno miejsce konfiguracji ścieżek źródeł danych (pliki źródłowe są POZA repozytorium: C:\\Gry\\BioOS-eval\\dane-zrodlowe\\).

Wczytywacze nieaktywne (brak pliku) zgłaszają to jawnie i nic nie budują. Dodanie PZH w przyszłości = ustawienie PZH_PATH + `python -I tools/build_pzh_asset.py` (osobny krok i osobny pomiar na zbiorze 4).
"""
import os

ROOT = os.environ.get("BIOOS_SOURCES", r"C:\Gry\BioOS-eval\dane-zrodlowe")
MATVARE_DIR = os.path.join(ROOT, "matvaretabellen")          # en_foods.json, nb_foods.json, en_nutrients.json (https://www.matvaretabellen.no/api/)
CIQUAL_XML_ZIP = os.path.join(ROOT, "ciqual", "ciqual_xml_2020.zip")   # XML_2020_07_07.zip z ciqual.anses.fr (data.gouv.fr, licencja fr-lo)
PZH_PATH = None                                               # plik PZH poda użytkownik; None = wczytywacz WYŁĄCZONY
ASSETS = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "assets")
REPORTS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "lexicon")

# wspólne reguły walidacji rekordu (punkt 7c): kcal vs 4B+9T+4W(netto)+2·błonnik (+7·alkohol), tolerancja, suma makro <= 100 g / 100 g
KCAL_TOLERANCE_REL = 0.20
KCAL_TOLERANCE_ABS = 25.0
MACRO_SUM_MAX = 100.5
