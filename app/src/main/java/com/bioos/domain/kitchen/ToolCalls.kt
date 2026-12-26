package com.bioos.domain.kitchen

import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.PolishText
import org.json.JSONObject

/** Ilość składnika: gramy albo sztuki (sztuki przelicza kod z wagi sztuki zapisanej przy produkcie — model niczego nie przelicza). */
data class Quantity(
    val grams: Double? = null, val pieces: Double? = null,
    /** Ilość „jak powiedziano”, gdy nie w gramach ani sztukach („1 szklanka”, „2 łyżki”, „250 ml”) — gramy liczy KOD ([MeasureResolver]). */
    val measure: String? = null,
    /** Rozmiar jaja (S/M/L/XL albo small/large…) — waga sztuki z danych USDA ([EggSize]). */
    val eggSize: EggSize? = null,
    /** Jednostka bez liczby („łyżki pieprzu”): nie jest ilością, aplikacja pyta o liczbę. */
    val unitOnly: String? = null
) {
    val isGiven: Boolean get() = grams != null || pieces != null || measure != null
}

/** Polecenie od modelu (albo, później, od silnika głosowego z natywnym wywoływaniem narzędzi). */
sealed class ToolCall {
    data class SearchProduct(val query: String) : ToolCall()
    /** [productId] ustawia UI po wyborze z listy kandydatów (wtedy nazwa służy tylko do opisu); model go nie podaje. */
    data class AddIngredient(val product: String, val quantity: Quantity, val productId: Long? = null,
        val localOnly: Boolean = false, val requireKnownPiece: Boolean = false,
        /** Tylko lokalny wybór z dyktowania. Parser narzędzi modelu nie przyjmuje tego pola. */
        val candidate: com.bioos.domain.products.ProductData? = null) : ToolCall()
    data class RemoveIngredient(val target: String) : ToolCall()
    data class ChangeAmount(val target: String, val quantity: Quantity) : ToolCall()
    /** Symulacja „co jeśli”; [apply] = true dopiero po poleceniu użytkownika („zrób tak”). */
    data class ReplaceIngredient(val target: String, val newProduct: String, val quantity: Quantity, val apply: Boolean, val newProductId: Long? = null,
        val requireResolved: Boolean = false) : ToolCall()
    data class SetPieceWeight(val product: String, val grams: Double, val productId: Long? = null) : ToolCall()
    data class SetDraft(val name: String?, val cookedWeightG: Double?, val portions: Int?) : ToolCall()
    /** Zmiana liczby porcji z PRZELICZENIEM gramatur (rozmowa o przepisie). */
    data class ScalePortions(val portions: Int) : ToolCall()
    /** Kroki przepisu (numery od 1). To propozycje: oryginał zmienia dopiero zapis potwierdzony przez użytkownika. */
    data class EditStep(val number: Int, val text: String) : ToolCall()
    data class AddStep(val text: String, val afterNumber: Int?) : ToolCall()
    data class RemoveStep(val number: Int) : ToolCall()
    /** Zapis dania wymaga potwierdzenia użytkownika — to polecenie tylko go o nie prosi. */
    data class SaveDish(val name: String?) : ToolCall()
    /** Zapis posiłku do dziennika wymaga potwierdzenia użytkownika — to polecenie tylko go o nie prosi. */
    data class SaveMeal(val mealType: MealType, val eatenGrams: Double?, val eatenPortions: Double?) : ToolCall()
    object ShowDaySums : ToolCall()
    /** Wywołanie WEWNĘTRZNE (przycisk w UI, nie model): przypisuje produkt z bazy do nieznanego składnika szkicu (numer od 1), zachowując gramaturę. */
    /** Wywołanie WEWNĘTRZNE: uruchamia drabinę wyszukiwania dla nieznanego składnika szkicu (np. po włączeniu szukania w internecie). */
    data class ResolveMissing(val lineIndex: Int, val name: String) : ToolCall()
    /** Wywołanie WEWNĘTRZNE (przycisk „Inny wariant”): zamienia produkt ZNANEGO składnika na wybrany wariant, gramatura zostaje. [name] = nazwa składnika w chwili wyboru. */
    data class SwapVariant(val lineIndex: Int, val productId: Long, val name: String) : ToolCall()
    data class AssignProduct(val lineIndex: Int, val productId: Long, val name: String = "") : ToolCall()
    /** Kolejka „do uzupełnienia”: pominięcie pytania o pozycję szkicu (numer od 1) — wraca na liście przeglądu na końcu rozmowy. */
    data class PendingSkip(val id: Int) : ToolCall()
    /** Rozstrzygnięcie pozycji z kolejki: [choice] = numer opcji (od 1) z kolejki albo [grams]. */
    data class PendingResolve(val id: Int, val choice: Int?, val grams: Double?) : ToolCall()
    /** Pokazuje oczekujące pozycje (stan liczy kod). */
    object PendingShow : ToolCall()
}

sealed class ParsedCall {
    data class Ok(val call: ToolCall) : ParsedCall()
    data class Invalid(val name: String, val reason: String) : ParsedCall()
}

/** Opis narzędzia (dla promptu; później także dla natywnego function calling). */
data class ToolSpec(val name: String, val description: String, val params: String)

object ToolSpecs {
    val ALL: List<ToolSpec> = listOf(
        ToolSpec("szukaj_produktu", "Szuka produktu w bazie użytkownika (bez liczb odżywczych).", "zapytanie"),
        ToolSpec("dodaj_skladnik", "Dodaje składnik do szkicu dania. Podaj gramy ALBO sztuki ALBO miarę (tekst dokładnie jak powiedział użytkownik: „1 szklanka”, „2 łyżki”, „250 ml”) — przeliczy aplikacja.", "produkt, gramy?, sztuki?, miara?, rozmiar? (jajka: S/M/L/XL)"),
        ToolSpec("usun_skladnik", "Usuwa składnik ze szkicu (nazwa albo numer z listy).", "skladnik"),
        ToolSpec("zmien_ilosc", "Zmienia ilość składnika w szkicu.", "skladnik, gramy?, sztuki?"),
        ToolSpec("podmien_skladnik", "Symuluje zamianę składnika i zwraca różnicę liczoną przez aplikację; zastosuj=true tylko gdy użytkownik zdecydował.", "skladnik, nowy_produkt, gramy?, sztuki?, zastosuj?"),
        ToolSpec("ustaw_wage_sztuki", "Zapisuje przy produkcie wagę jednej sztuki, gdy użytkownik ją podał.", "produkt, gramy"),
        ToolSpec("ustaw_szkic", "Ustawia nazwę szkicu, wagę gotowego dania i liczbę porcji.", "nazwa?, waga_gotowego_dania_g?, porcje?"),
        ToolSpec("skaluj_porcje", "Zmienia liczbę porcji i proporcjonalnie przelicza gramatury składników (nie podawaj wartości odżywczych — policzy aplikacja).", "porcje"),
        ToolSpec("ustaw_krok", "Zmienia treść kroku przepisu (numer od 1). To propozycja — użytkownik zatwierdza zapis w aplikacji.", "numer, tekst"),
        ToolSpec("dodaj_krok", "Dodaje krok przepisu na końcu albo po wskazanym numerze.", "tekst, po_kroku?"),
        ToolSpec("usun_krok", "Usuwa krok przepisu (numer od 1).", "numer"),
        ToolSpec("zapisz_danie", "Prosi użytkownika o potwierdzenie zapisu dania (nie zapisuje samo).", "nazwa?"),
        ToolSpec("zapisz_posilek", "Prosi użytkownika o potwierdzenie zapisu posiłku do dziennika (nie zapisuje samo).", "typ: sniadanie|drugie_sniadanie|obiad|kolacja|przekaska, zjedzone_gramy?, zjedzone_porcje?"),
        ToolSpec("pokaz_sumy_dnia", "Pokazuje dzisiejsze sumy z dziennika.", ""),
        ToolSpec("pomin_pytanie", "Pomija pytanie o pozycję szkicu (numer z KOLEJKI); pozycja wróci na liście przeglądu na końcu rozmowy.", "id"),
        ToolSpec("rozstrzygnij", "Rozstrzyga pozycję z KOLEJKI: wybor = numer opcji z kolejki ALBO gramy.", "id, wybor?, gramy?"),
        ToolSpec("pokaz_oczekujace", "Pokazuje pozycje czekające na rozstrzygnięcie (stan liczy aplikacja).", "")
    )
}

/** Zamiana nazwy narzędzia i argumentów (JSON) na [ToolCall] z walidacją; nazwy z polskimi znakami i bez są równoważne. */
object ToolCallParser {
    private fun norm(s: String) = PolishText.fold(s).trim().replace(' ', '_')

    fun parse(rawName: String, args: JSONObject?): ParsedCall {
        val name = norm(rawName)
        val a = args ?: JSONObject()
        fun str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            a.keys().asSequence().firstOrNull { norm(it) == k }?.let { key -> if (a.isNull(key)) null else a.optString(key).trim().ifEmpty { null } }
        }
        fun num(vararg keys: String): Double? = keys.firstNotNullOfOrNull { k ->
            a.keys().asSequence().firstOrNull { norm(it) == k }?.let { key ->
                if (a.isNull(key)) null else a.optString(key).replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            }
        }
        fun bool(k: String): Boolean = a.keys().asSequence().firstOrNull { norm(it) == k }?.let { a.optBoolean(it, false) } ?: false
        fun qty() = Quantity(num("gramy", "gram", "g"), num("sztuki", "sztuk", "ilosc_sztuk"), measure = str("miara", "ilosc", "ilosc_tekst"), eggSize = str("rozmiar")?.let { EggSize.ofEu(it) ?: EggSize.ofWord(it) })
        fun bad(reason: String) = ParsedCall.Invalid(rawName, reason)

        return when (name) {
            "szukaj_produktu" -> str("zapytanie", "produkt", "nazwa")?.let { ParsedCall.Ok(ToolCall.SearchProduct(it)) } ?: bad("brak pola „zapytanie”")
            "dodaj_skladnik" -> {
                val p = str("produkt", "nazwa", "skladnik") ?: return bad("brak pola „produkt”")
                ParsedCall.Ok(ToolCall.AddIngredient(p, qty()))
            }
            "usun_skladnik" -> str("skladnik", "produkt", "numer")?.let { ParsedCall.Ok(ToolCall.RemoveIngredient(it)) } ?: bad("brak pola „skladnik”")
            "zmien_ilosc" -> {
                val t = str("skladnik", "produkt", "numer") ?: return bad("brak pola „skladnik”")
                ParsedCall.Ok(ToolCall.ChangeAmount(t, qty()))
            }
            "podmien_skladnik" -> {
                val t = str("skladnik", "stary_produkt") ?: return bad("brak pola „skladnik”")
                val n = str("nowy_produkt", "produkt", "na") ?: return bad("brak pola „nowy_produkt”")
                ParsedCall.Ok(ToolCall.ReplaceIngredient(t, n, qty(), bool("zastosuj")))
            }
            "ustaw_wage_sztuki" -> {
                val p = str("produkt", "nazwa") ?: return bad("brak pola „produkt”")
                val g = num("gramy", "gram", "g", "waga") ?: return bad("brak pola „gramy”")
                ParsedCall.Ok(ToolCall.SetPieceWeight(p, g))
            }
            "ustaw_szkic" -> ParsedCall.Ok(ToolCall.SetDraft(str("nazwa"), num("waga_gotowego_dania_g", "waga_gotowego_dania", "waga_gotowego"), num("porcje", "porcji")?.toInt()))
            "skaluj_porcje" -> (num("porcje", "porcji")?.toInt())?.let { ParsedCall.Ok(ToolCall.ScalePortions(it)) } ?: bad("brak pola „porcje”")
            "ustaw_krok" -> {
                val n = num("numer", "krok")?.toInt() ?: return bad("brak pola „numer”")
                ParsedCall.Ok(ToolCall.EditStep(n, str("tekst", "tresc") ?: return bad("brak pola „tekst”")))
            }
            "dodaj_krok" -> ParsedCall.Ok(ToolCall.AddStep(str("tekst", "tresc") ?: return bad("brak pola „tekst”"), num("po_kroku", "po", "numer")?.toInt()))
            "usun_krok" -> (num("numer", "krok")?.toInt())?.let { ParsedCall.Ok(ToolCall.RemoveStep(it)) } ?: bad("brak pola „numer”")
            "zapisz_danie" -> ParsedCall.Ok(ToolCall.SaveDish(str("nazwa")))
            "zapisz_posilek" -> {
                val raw = str("typ", "typ_posilku") ?: return bad("brak pola „typ” (sniadanie, drugie_sniadanie, obiad, kolacja, przekaska)")
                val type = mealTypeOf(raw) ?: return bad("nieznany typ posiłku „$raw”")
                ParsedCall.Ok(ToolCall.SaveMeal(type, num("zjedzone_gramy", "gramy"), num("zjedzone_porcje", "porcje")))
            }
            "pokaz_sumy_dnia" -> ParsedCall.Ok(ToolCall.ShowDaySums)
            "pomin_pytanie" -> num("id", "numer")?.toInt()?.let { ParsedCall.Ok(ToolCall.PendingSkip(it)) } ?: bad("brak pola „id”")
            "rozstrzygnij" -> {
                val id = num("id", "numer")?.toInt() ?: return bad("brak pola „id”")
                val choice = num("wybor", "opcja")?.toInt(); val grams = num("gramy", "gram", "g")
                if (choice == null && grams == null) return bad("podaj „wybor” albo „gramy”")
                ParsedCall.Ok(ToolCall.PendingResolve(id, choice, grams))
            }
            "pokaz_oczekujace" -> ParsedCall.Ok(ToolCall.PendingShow)
            else -> bad("nieznane narzędzie")
        }
    }

    fun mealTypeOf(raw: String): MealType? = when (norm(raw)) {
        "sniadanie", "breakfast" -> MealType.BREAKFAST
        "drugie_sniadanie", "second_breakfast" -> MealType.SECOND_BREAKFAST
        "obiad", "lunch" -> MealType.LUNCH
        "kolacja", "dinner" -> MealType.DINNER
        "przekaska", "snack", "podwieczorek" -> MealType.SNACK
        else -> null
    }
}
