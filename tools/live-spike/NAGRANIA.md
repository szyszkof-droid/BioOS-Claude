# Nagrania użytkownika do spike'u rozmowy live (pojedyncze wypowiedzi, nagranie ciągłe, "Hej Bajo", szum tła)

Cel: sprawdzić na NAGRANIACH Z TWOJEJ KUCHNI (twój głos, szum, odległość) trzy rzeczy: (1) czy asystent poprawnie rozumie pojedyncze wypowiedzi, (2) jak radzi sobie z ciągłą rozmową w kuchni, (3) czy słowo "Hej Bajo" da się wykryć i czy szum nie wywołuje fałszywych aktywacji.
Nagrania służą WYŁĄCZNIE do testu: idą tylko do API Gemini (pliki z wypowiedziami) albo są analizowane lokalnie (próbki "Hej Bajo" i szum), nie są nigdzie publikowane i są KASOWANE po teście. Nie nagrywaj niczego prywatnego ani zdrowotnego.

## Warunki wspólne
- Telefon (np. aplikacja Dyktafon), mikrofon w stronę ust, o ile nie napisano inaczej: **1–2 m od mówiącego** (telefon na blacie).
- W tle (przy plikach L, C) **szum kuchenny**: okap, albo płynąca woda, albo telewizor — jeden rodzaj tła na plik, napisz w nazwie lub w wiadomości jaki.
- Przed i po nagraniu zostaw ok. 1 s ciszy (tła). Nie przycinaj, nie poprawiaj, nie nakładaj filtrów.
- Format: dowolny z telefonu (m4a, mp3, ogg, opus, wav, 3gp). Zalecane: m4a albo wav, mono, jakość standardowa.

## Pliki i dokładne nazwy (rozszerzenie dowolne, wielkość liter bez znaczenia)
| Nazwa | Co to jest | Ile |
|---|---|---|
| `L01` … `L10` | 10 pojedynczych wypowiedzi (treść: plik `CO_POWIEDZIEC.md`) — OSOBNY plik na każdą | 10 plików, każda ok. 3–6 s |
| `C01` | JEDNO nagranie ciągłe ok. 3 min w kuchni (scenariusz niżej) | 1 plik, ok. 3 min |
| `W01` … `W20` | 20 próbek wywołania "Hej Bajo" (tabela niżej) — OSOBNY plik na każdą | 20 plików, każda ok. 2–3 s |
| `N01` … `N05` | szum tła BEZ słowa wywołującego (lista niżej), każdy ok. 1 min | 5 plików, razem ok. 5 min |

### C01 — nagranie ciągłe (ok. 3 min, okap albo woda w tle)
Gotuj albo udawaj gotowanie i mów do asystenta tak, jak w prawdziwej kuchni. W trakcie: **6–8 składników** (z ilościami, markowe i zwykłe, szklanki i łyżki, gramy), **przerwy 5–10 s** między wypowiedziami (cisza lub dźwięki kuchni), **dwie krótkie rozmowy obok** (np. do domownika o czymś niezwiązanym z jedzeniem; nie mów wtedy "Hej Bajo"). Jedna poprawka w trakcie ("nie, to było…") mile widziana. Nie musisz niczego czytać z kartki, ważne, żeby było naturalnie.

### W01–W20 — "Hej Bajo" (jedno wypowiedzenie na plik; po wypowiedzeniu ok. 1 s ciszy)
| Pliki | Odległość od telefonu | Jak mówisz |
|---|---|---|
| W01–W05 | 0,5 m | W01 normalnie; W02 normalnie; W03 cicho (jak w nocy); W04 głośno; W05 szybko |
| W06–W10 | 1 m | W06 normalnie; W07 normalnie; W08 cicho; W09 głośno; W10 szybko |
| W11–W15 | 2 m | W11 normalnie; W12 normalnie; W13 cicho; W14 głośno; W15 szybko |
| W16–W20 | 3 m | W16 normalnie; W17 normalnie; W18 cicho; W19 głośno; W20 z kuchenną robotą w tle (okap albo woda) |
Mów "Hej Bajo" po polsku, jak do kogoś w kuchni; bez wydłużania i bez śpiewania. Pliki W01–W19 nagraj w ciszy domowej (bez okapu), tylko W20 z szumem.

### N01–N05 — szum tła BEZ słowa wywołującego (ok. 1 min każdy, razem ok. 5 min)
| Plik | Co jest w tle |
|---|---|
| N01 | okap (włączony na typowym biegu) |
| N02 | płynąca woda (kran albo zmywarka) |
| N03 | rozmowa obok (dwie osoby rozmawiają o czymś niezwiązanym z gotowaniem; nikt nie mówi "Hej Bajo" ani nic podobnego) |
| N04 | telewizor (zwykły program z mową; bez reklamy z "Bajo") |
| N05 | zwykłe dźwięki kuchni (szuflady, garnki, stuk noża) bez mowy |

## Gdzie wrzucić
Folder: **`C:\Gry\BioOS-eval\live-spike\nagrania_uzytkownika\`** (poza repozytorium; plików stamtąd nie commitujemy).
Sposoby:
1. USB (tryb przesyłania plików): skopiuj pliki z telefonu do tego folderu (zachowaj nazwy `L01`, `C01`, `W01`, `N01`…).
2. Albo napisz mi, w jakim folderze na telefonie leżą nagrania — ściągnę je przez `adb pull` (telefon musi być odblokowany z włączonym debugowaniem USB).
Napisz, jakie tło było przy L i C (okap/woda/TV).

## Przebieg (robi asystent po wrzuceniu plików)
1. Konwersja do 16 kHz mono PCM: `python -I -X utf8 tools/live-spike/convert_live.py C:\Gry\BioOS-eval\live-spike\nagrania_uzytkownika C:\Gry\BioOS-eval\live-spike\variants\live` (ffmpeg z pakietu poza repozytorium; L dostają dopełnienie 0,5 s ciszy z przodu i 1,5 s z tyłu).
2. L01–L10: dwa przebiegi (bez i z kontekstem), VAD klienta, ocena zamrożona (`scoring_criteria.md`); wynik raportowany OSOBNO od nagrań TTS.
3. C01: osobna analiza ciągła (ile składników wykryto, ile rozmów obok pominięto, opóźnienia).
4. W01–W20 i N01–N05: ocena wykrywania słowa wywołującego i fałszywych aktywacji (część 3 polecenia, tylko ocena wykonalności).
5. Po teście: skasowanie WSZYSTKICH nagrań (oryginały i skonwertowane). Koszt API tylko za L01–L10 i C01 (ok. 0,3–0,5 USD).
