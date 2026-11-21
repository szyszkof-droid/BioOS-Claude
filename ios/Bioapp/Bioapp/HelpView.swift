import SwiftUI

struct HelpView: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    VStack(alignment: .leading, spacing: 12) {
                        Label("Pierwszy wpis", systemImage: "mic.fill")
                            .font(.subheadline.weight(.semibold)).foregroundStyle(JournalStyle.pistachio)
                        Text("„200 gram serka, dwa jajka, to wszystko”.")
                            .font(.system(.title, design: .serif, weight: .medium))
                        Text("Otwórz Bioapp i przy pierwszym użyciu zezwól na mikrofon i rozpoznawanie mowy. Gdy zobaczysz „Słucham”, wypowiedz przykład. W tabeli pojawią się dwa osobne wiersze.")
                            .font(.body)
                    }
                    .foregroundStyle(.white).padding(20).frame(maxWidth: .infinity, alignment: .leading)
                    .background(JournalStyle.pine, in: RoundedRectangle(cornerRadius: 22))

                    VStack(spacing: 0) {
                        topic("Jak ustawić „hej bajo”?", icon: "waveform") {
                            Text("1. Na iOS 18 lub nowszym otwórz Skróty. Utwórz skrót z czynnością Bioapp „Dyktuj produkty” i nazwij go „Dyktuj do Bioapp”.")
                            Text("2. W Ustawieniach iPhone’a wybierz Dostępność → Skróty głosowe. Dodaj czynność, wybierz swój skrót i nagraj frazę „hej bajo”.")
                            Text("3. Powiedz „hej bajo”. Poczekaj na przyciemnienie ekranu lub wibrację, zanim wymienisz pierwszy produkt. Zablokowany iPhone może poprosić o Face ID.")
                            Text("Z angielską Siri możesz też powiedzieć „Hey Siri, open Bioapp”. Produkty nadal dyktujesz po polsku.")
                        }
                        Divider()
                        topic("Jak rozdzielać produkty?", icon: "list.bullet") {
                            Text("Zacznij kolejny produkt od ilości, np. „100 gram ryżu, 2 jajka”. Możesz też zrobić krótką przerwę. Słowo „dalej” wymusza nowy wiersz.")
                            Text("Mów „to wszystko”, gdy lista jest gotowa. Bioapp zapisze wiersze i wyłączy mikrofon. Kolejna sesja dopisze następne produkty.")
                            Text("Możesz wplatać obce nazwy, np. „1 Milky Way”. Jeśli iPhone przekręci nazwę, stuknij zapisany wiersz i popraw pisownię. Przy kolejnych sesjach Bioapp podpowiada ją podczas rozpoznawania.")
                        }
                        Divider()
                        topic("Jak wpisać lub poprawić produkt?", icon: "square.and.pencil") {
                            Text("„Wpisz ręcznie” wyłącza mikrofon. Wpisz lub wklej listę, po jednym produkcie w każdej linii, i stuknij „Zapisz”. Wiersze trafią do dnia widocznego w edytorze.")
                            Text("Stuknij nazwę zapisanego produktu, aby ją poprawić. Klawiszem Return możesz rozbić wpis na kilka wierszy. Wstrzymaną listę głosową możesz później wznowić lub zapisać.")
                        }
                        Divider()
                        topic("Gdzie są wpisy z innych dni?", icon: "calendar") {
                            Text("Stuknij dzień na pasku tygodnia albo otwórz kalendarz przy dacie. Kropka oznacza dzień z wpisami. O północy zaczyna się nowa tabela według czasu iPhone’a.")
                            Text("Cała lista głosowa trafia do dnia, w którym ją zapiszesz. Sesja rozpoczęta przed północą i zakończona po północy trafi do nowego dnia.")
                        }
                        Divider()
                        topic("Jak skopiować do MyFitnessPal?", icon: "doc.on.doc") {
                            Text("„Kopiuj” przy wierszu kopiuje tylko ten produkt z ilością. „Kopiuj dzień” kopiuje całą wybraną tabelę, po jednym produkcie w linii. Przejdź do MyFitnessPal lub Notatek i wybierz „Wklej”.")
                        }
                        Divider()
                        topic("Jak dyktować przy ciemnym ekranie?", icon: "moon") {
                            Text("Gdy mikrofon jest gotowy, Bioapp ustawia jasność na minimum. Po zakończeniu lub wstrzymaniu przywraca poprzednią jasność. Sama cisza pozostawia mikrofon włączony.")
                            Text("Aby kontynuować po blokadzie, przed sesją w ustawieniach Bioapp włącz „Dyktuj po zablokowaniu ekranu”. Po uruchomieniu mikrofonu naciśnij przycisk boczny. Sesja będzie słuchać również po przełączeniu aplikacji, aż powiesz „to wszystko”.")
                            Text("Aby uruchamiać Bioapp z wyłączonym mikrofonem, wyłącz „Włączaj mikrofon po otwarciu”.")
                        }
                        Divider()
                        topic("Jak wrócić na ekran początkowy?", icon: "house") {
                            Text("W aplikacji Skróty utwórz „Powrót Bioapp” z jedną czynnością przejścia do ekranu początkowego (Go to Home Screen). W ustawieniach Bioapp włącz „Wróć na ekran początkowy”. Gdy dyktujesz w aplikacji, „to wszystko” zapisze listę i uruchomi ten skrót.")
                        }
                    }
                    .padding(.horizontal, 15).journalSurface()
                }
                .padding(18).frame(maxWidth: 620).frame(maxWidth: .infinity)
            }
            .background(JournalStyle.paper)
            .navigationTitle("Jak używać Bioapp").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Gotowe") { dismiss() } } }
        }
        .tint(JournalStyle.tint)
        .presentationDragIndicator(.visible)
    }

    private func topic<Content: View>(_ title: String, icon: String, @ViewBuilder content: @escaping () -> Content) -> some View {
        DisclosureGroup {
            VStack(alignment: .leading, spacing: 12) { content() }
                .font(.body).foregroundStyle(.primary)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 15)
        } label: {
            Label {
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
            } icon: {
                Image(systemName: icon).frame(width: 24).foregroundStyle(JournalStyle.tint)
            }
            .frame(minHeight: 48)
        }
    }
}
