# Nagrania na żywo do spike'u rozmowy live (10 wypowiedzi)

Cel: sprawdzić, czy asystent live poprawnie wywołuje narzędzia na NAGRANIACH Z KUCHNI (twój głos, szum, odległość). Nagrania służą tylko do testu: idą wyłącznie do API Gemini w teście i są kasowane po teście.

## Co nagrać (każda wypowiedź = OSOBNY plik, mów naturalnie, jak do asystenta)
| Plik | Powiedz |
|---|---|
| L01 | „Serek wiejski Piątnica, dwieście gramów.” |
| L02 | „Szklanka mleka.” |
| L03 | „Jajka M, trzy sztuki.” |
| L04 | „Dwie łyżki cukru.” |
| L05 | „Sto pięćdziesiąt gramów cebuli.” |
| L06 | „Hej, kto wynosił śmieci?”  (rozmowa obok — asystent ma to zignorować; powiedz do kogoś w kuchni) |
| L07 | „Nie, jajek było cztery.”  (poprawka) |
| L08 | „Dodaj jeszcze kakao Deco Moreno, dziesięć gramów.” |
| L09 | „Usuń cebulę.” |
| L10 | „Ile to razem?” |

Kolejność ma znaczenie (stan szkicu przechodzi między wypowiedziami: jajka → poprawka, cebula → usunięcie).

## Warunki nagrania
- Telefon (np. aplikacja Dyktafon), mikrofon w stronę ust, **1–2 m od mówiącego** (np. telefon na blacie).
- W tle **szum kuchenny**: włączony okap, albo płynąca woda, albo telewizor — to samo tło przy wszystkich 10 nagraniach.
- Przed i po wypowiedzi zostaw ok. 0,5–1 s ciszy (tła). Nie przycinaj nagrań.
- Nie nagrywaj niczego, co zdradza dane zdrowotne ani prywatne rozmowy (L06 to jedno zdanie o śmieciach).

## Format i przekazanie
- Dowolny format telefonu (m4a, mp3, ogg, opus, wav, 3gp…), nazwy plików zaczynają się od `L01` … `L10` (rozszerzenie dowolne).
- Wrzuć je do katalogu `C:\Gry\BioOS-eval\live-spike\nagrania_uzytkownika\` (poza repozytorium).
- Konwersję do 16 kHz mono PCM (z 0,5 s ciszy z przodu i 1,5 s z tyłu) robi `tools/live-spike/convert_live.py` (ffmpeg z pakietu imageio-ffmpeg zainstalowanego poza repo).

## Przebieg (robi asystent po wrzuceniu plików)
1. `python -I -X utf8 tools/live-spike/convert_live.py C:\Gry\BioOS-eval\live-spike\nagrania_uzytkownika C:\Gry\BioOS-eval\live-spike\variants\live`
2. Dwa przebiegi (bez kontekstu i z kontekstem), VAD klienta (nasz `EndpointDetector`), `LIVE_SCEN=scenarios_live.tsv`.
3. Kasowanie oryginałów i skonwertowanych nagrań.
Koszt: ok. 0,10–0,15 USD za oba przebiegi (10 wypowiedzi, cennik ze streszczenia dokumentacji).
