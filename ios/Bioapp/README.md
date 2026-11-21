# Bioapp na iPhone’a

Po skonfigurowaniu Skrótu głosowego powiedz **„hej bajo”**. Gdy ekran się przyciemni lub poczujesz krótką wibrację, wymień produkty po polsku. Powiedz **„to wszystko”**, aby wyłączyć mikrofon i dopisać listę do tabeli dnia.

Stuknij **?** w prawym górnym rogu ekranu dziennika, aby otworzyć instrukcję dostępną offline. Otwarcie pomocy wstrzymuje dyktowanie i zachowuje rozpoznany tekst jako szkic.

## Instalacja na iPhonie 15 Pro

1. Na Macu rozpakuj projekt i otwórz **Bioapp.xcodeproj** w Xcode 16 lub nowszym. Wybierz wersję Xcode obsługującą iOS zainstalowany na Twoim telefonie. Aplikacja wymaga iOS 17 lub nowszego.
2. W **Xcode → Settings → Accounts** (lub **Apple Accounts**) zaloguj się na konto Apple. W projekcie wybierz cel **Bioapp → Signing & Capabilities**, włącz **Automatically manage signing** i wybierz swój zespół. Jeśli identyfikator jest zajęty, wpisz własny **Bundle Identifier**.
3. Podłącz odblokowanego iPhone’a do Maca, zaufaj komputerowi i wybierz telefon jako urządzenie docelowe. Jeżeli Xcode o to poprosi, włącz na iPhonie **Ustawienia → Prywatność i ochrona → Tryb deweloperski** i postępuj zgodnie z komunikatem.
4. Wybierz schemat **Bioapp**, naciśnij **Run ▶** i przy pierwszym uruchomieniu zezwól na mikrofon oraz rozpoznawanie mowy. Przy instalacji przez bezpłatny **Personal Team** profil jest ważny siedem dni. Aby odnowić go na telefonie, uruchom projekt ponownie z Xcode. [Instalacja i podpisywanie w Xcode](https://developer.apple.com/documentation/xcode/running-your-app-on-simulated-or-physical-devices) · [Konto Apple i Personal Team](https://developer.apple.com/help/account/basics/about-your-developer-account/)

## Uruchamianie hasłem „hej bajo”

Z angielską Siri powiedz **„Hey Siri, open Bioapp”**. To wystarczy do otwarcia aplikacji. Po komunikacie **„Słucham”** podawaj ilości i produkty po polsku. Język dyktowania w Bioapp jest ustawiony na polski niezależnie od języka Siri. Gdy Bioapp jest już na ekranie, możesz użyć **„Hey Siri, log food in Bioapp”**, aby ponownie wywołać dyktowanie. iPhone może poprosić o odblokowanie. [Otwieranie aplikacji przez Siri](https://support.apple.com/en-ie/guide/iphone/iph6d2882a8f/ios)

Na iOS 18 lub nowszym możesz też wywołać Bioapp własnym hasłem bez Siri. Najpierw otwórz Bioapp raz na odblokowanym telefonie i przyznaj uprawnienia.

1. W aplikacji **Skróty** utwórz skrót z czynnością **Bioapp → Dyktuj produkty**. Nazwij go **Dyktuj do Bioapp**.
2. Wybierz **Ustawienia → Dostępność → Skróty głosowe**, dodaj czynność i wskaż **Dyktuj do Bioapp**.
3. Wpisz i powtórz **„hej bajo”** tak, jak będziesz to wymawiać. Tej frazy nasłuchuje iOS. Włączone Skróty głosowe mogą pokazywać wskaźnik użycia mikrofonu także po zakończeniu sesji Bioapp. [Instrukcja Apple dotycząca skrótów głosowych](https://support.apple.com/en-gb/guide/iphone/iph7f242ea2c/ios)

Powiedz **„hej bajo”**, zrób pauzę do przyciemnienia ekranu lub krótkiej wibracji i dopiero wtedy powiedz **„200 gram serka, to wszystko”**. Bioapp dostaje dźwięk od chwili uruchomienia własnego mikrofonu. Przy wypowiedzeniu całości jednym ciągiem początek produktu może zginąć. Wibracja zależy od ustawień haptyki iPhone’a. Gdy telefon jest zablokowany, otwarcie aplikacji może wymagać odblokowania.

## Powrót na ekran początkowy po „to wszystko”

1. W aplikacji **Skróty** utwórz skrót o dokładnej nazwie **Powrót Bioapp**.
2. Dodaj jedną czynność przejścia do ekranu początkowego. Wyszukaj **„ekran początkowy”** lub, w angielskim interfejsie, **„Go to Home Screen”**. Uruchom skrót raz, aby sprawdzić działanie.
3. W Bioapp otwórz **Ustawienia ⚙ → Wróć na ekran początkowy**. Po zapisie aplikacja wywoła skonfigurowany skrót. Przy domyślnym ustawieniu mikrofon wyłącza się, a zapisana tabela pozostaje na ekranie. [Uruchamianie skrótów przez inne aplikacje](https://support.apple.com/guide/shortcuts/run-a-shortcut-from-a-url-apd624386f42/ios)

## Przykład listy

Po wypowiedzi „200 gram serka wiejskiego Piątnica, szklanka Coca-Coli, 20 gram masła, 100 gram makaronu, 50 gram ryżu, 150 gram kurczaka, to wszystko” przycisk **Kopiuj dzień** skopiuje taki tekst, jeżeli to pierwsza lista tego dnia:

```text
200 g serka wiejskiego Piątnica
szklanka Coca-Coli
20 g masła
100 g makaronu
50 g ryżu
150 g kurczaka
```

Nowa ilość, wyrażenie takie jak „szklanka”, interpunkcja i przerwy pomagają rozdzielić produkty. Krótkie nazwy wypowiedziane bez ilości i bez przerwy bywają niejednoznaczne. **„Dalej”** wymusza podział. Podczas dyktowania widać podgląd, a po zapisie można stuknąć nazwę produktu, poprawić tekst lub rozbić go na kilka wierszy klawiszem Return.

Nazwy obcojęzyczne możesz wplatać w polskie zdanie. Z transkrypcji „jeden milky wej dwieście gramów kordon blu to wszystko” Bioapp zapisze **1 Milky Way** i **200 g cordon bleu**. Aplikacja poprawia znane warianty zapisu. Przy kolejnych dyktowaniach podpowiada systemowi Apple również krótkie nazwy z produktów wpisanych lub poprawionych przez Ciebie. Rozpoznanie nowej marki zależy od tego, jak iPhone usłyszy wypowiedź. [Podpowiedzi nazw w rozpoznawaniu mowy Apple](https://developer.apple.com/documentation/speech/sfspeechrecognitionrequest/contextualstrings)

## Wpisywanie ręczne

Stuknij **Wpisz ręcznie**, aby wyłączyć mikrofon i otworzyć klawiaturę. Wpisz lub wklej produkty, każdy w osobnej linii, i stuknij **Zapisz**. Wiersze trafią do dnia widocznego w edytorze. Możesz wcześniej wybrać inną datę w kalendarzu. Jeśli rozpocząłeś dyktowanie, jego dotychczas rozpoznana część pozostaje osobnym szkicem, który możesz potem wznowić lub zapisać.

Przycisk **Wyłącz mikrofon** wstrzymuje samo dyktowanie. Aby Bioapp po otwarciu czekała na Twój wybór, wyłącz **Ustawienia → Dyktowanie → Włączaj mikrofon po otwarciu**. Nadal możesz uruchomić mikrofon przyciskiem **Dyktuj produkty**.

## Daty, schowek i mikrofon

- **Kalendarz** otworzysz, stukając datę. Kropki oznaczają dni z wpisami. O północy widok bieżącego dnia przechodzi na nową datę według zegara iPhone’a. Gdy aplikacja jest uśpiona, nowy dzień jest dostępny od razu po jej otwarciu.
- O przypisaniu sesji głosowej decyduje lokalna data wypowiedzenia „to wszystko” lub zapisania szkicu. Sesja zakończona po północy trafi do nowego dnia, także gdy zaczęła się poprzedniego wieczoru.
- **Kopiuj dzień** kopiuje wszystkie pozycje wybranego dnia, po jednej w linii. **Kopiuj** obok produktu kopiuje tylko ten wpis z ilością, np. **200 g cordon bleu**, do wklejenia w MyFitnessPal.
- Podczas nasłuchu na pierwszym planie Bioapp ustawia **minimalną jasność**. Po zapisie, wstrzymaniu, otwarciu edytora lub opuszczeniu aplikacji przywraca wcześniejszą jasność. W trybie domyślnym telefon pozostaje odblokowany, a przejście do innej aplikacji wstrzymuje mikrofon.
- Jeśli chcesz dyktować z zablokowanym ekranem, przed rozpoczęciem sesji włącz **Ustawienia Bioapp → Dyktuj po zablokowaniu ekranu**. Po wibracji zablokuj iPhone’a przyciskiem bocznym lub poczekaj na systemową autoblokadę. Rozpoczęta sesja działa wtedy także po przełączeniu aplikacji. **„To wszystko”** kończy ją i zapisuje listę w tle. Jeśli po blokadzie chcesz całkowicie czarny ekran, na iPhonie 15 Pro wyłącz opcję **Zawsze włączony** w ustawieniach ekranu i jasności. [Ustawienia ekranu blokady](https://support.apple.com/en-mt/guide/iphone/iph7117338a8/ios)
- Cisza pozostawia mikrofon włączony. Otwarcie kalendarza lub przerwanie dostępu do mikrofonu przez połączenie telefoniczne wstrzymuje sesję i zachowuje dotychczas rozpoznany tekst jako szkic.
- Dziennik jest plikiem lokalnym na iPhonie. Bioapp zapisuje tekst. Systemowe rozpoznawanie polskiej mowy może potrzebować internetu i korzystać z serwerów Apple. [Obsługa języków rozpoznawania mowy](https://developer.apple.com/documentation/speech/sfspeechrecognizer/supportedlocales())

## Sprawdzenie projektu

Testy podziału produktów uruchom z katalogu projektu poleceniem `node --test Tests/products.test.cjs`. Korzystają z tego samego pliku, który aplikacja wykonuje przez JavaScriptCore.

Test zapisu, odczytu szkicu, dopisywania i zmiany dnia możesz uruchomić na Macu:

```sh
xcrun swiftc Bioapp/Journal.swift Tests/JournalChecks.swift -o /tmp/bioapp-journal-checks
/tmp/bioapp-journal-checks
```

Pierwszą próbę wykonaj na odblokowanym iPhonie. Powiedz „hej bajo”, poczekaj na przyciemnienie lub wibrację, a następnie „200 gram serka, to wszystko”. Sprawdź, czy wróciła jasność i czy tabela ma jeden nowy wiersz. W drugiej próbie włącz dyktowanie po zablokowaniu, rozpocznij sesję, zablokuj ekran, odczekaj ponad minutę i powiedz „dwa jajka, to wszystko”. Po odblokowaniu sprawdź zapis oraz stan mikrofonu. Sprawdź też, czy Twój iPhone poprosi o Face ID przy wywołaniu nowej sesji z ekranu blokady.
