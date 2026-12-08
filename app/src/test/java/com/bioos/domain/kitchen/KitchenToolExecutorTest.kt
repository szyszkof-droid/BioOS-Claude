package com.bioos.domain.kitchen

import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.MealType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenToolExecutorTest {

    private fun run(e: Kit.Env, vararg calls: ToolCall) = runBlocking { calls.map { e.executor.execute(it) } }
    private fun grams(g: Double) = Quantity(grams = g)

    @Test fun `dodanie po nazwie z marka i literowka - produkt z bazy, gramy zapisane w szkicu`() = runBlocking {
        val e = Kit.Env()
        val r = e.executor.execute(ToolCall.AddIngredient("serek wiejski piatnica", grams(200.0))) as ToolResult.Ok
        assertTrue(r.message, "Serek wiejski naturalny" in r.message && "200" in r.message)
        assertEquals(listOf(4L to 200.0), e.drafts.draft.ingredients.map { it.productId to it.grams })
        e.executor.execute(ToolCall.AddIngredient("kakao deco morena", grams(10.0)))
        assertEquals(listOf(4L, 6L), e.drafts.draft.ingredients.map { it.productId })
    }

    @Test fun `wieloznaczne trafienie - pyta i nic nie dodaje`() = runBlocking {
        val e = Kit.Env()
        val r = e.executor.execute(ToolCall.AddIngredient("mleko", grams(200.0))) as ToolResult.Ambiguous
        assertEquals(setOf(8L, 9L), r.candidates.map { it.id }.toSet())
        // składnik z gramami czeka w szkicu jako „do wyboru” (nieznany, z nazwą z wypowiedzi); nic nie ma produktu
        assertEquals(1, e.drafts.draft.ingredients.size); assertEquals(null, e.drafts.draft.ingredients.single().productId); assertEquals(200.0, e.drafts.draft.ingredients.single().grams, 0.0)
        assertTrue(r.message.contains("2 opcji") && r.message.contains("do wyboru"))
    }

    @Test fun `nieznany produkt z gramatura - w szkicu jako NIEZNANY, z podpowiedzia skanu, bez wartosci`() = runBlocking {
        val e = Kit.Env()
        val r = e.executor.execute(ToolCall.AddIngredient("tajemniczy twarożek", grams(150.0))) as ToolResult.UnknownProduct
        assertTrue(r.addedAsUnknown); assertTrue(r.message, "NIEZNANY" in r.message && "bez wartości odżywczych" in r.message)
        val ev = DraftEvaluator.evaluate(e.drafts.draft, e.catalog.products.associateBy { it.id }, emptyList())
        assertEquals(listOf("tajemniczy twarożek"), ev.unknownNames); assertTrue(ev.partial); assertFalse(ev.savable)
        assertNull(ev.calculation) // żadnych wartości dla nieznanego produktu
    }

    @Test fun `nieznany produkt bez gramatury - trafia do szkicu jako do uzupelnienia (0 g, bez produktu)`() = runBlocking {
        val e = Kit.Env()
        val r = e.executor.execute(ToolCall.AddIngredient("tajemniczy twarożek", Quantity())) as ToolResult.UnknownProduct
        assertTrue(r.addedAsUnknown); assertEquals(0.0, e.drafts.draft.ingredients.single().grams, 0.0); assertNull(e.drafts.draft.ingredients.single().productId)
    }

    @Test fun `nieznany skladnik czekajacy w szkicu dostaje produkt po dodaniu go do bazy`() = runBlocking {
        val e = Kit.Env()
        e.executor.execute(ToolCall.AddIngredient("twarożek zielony", grams(150.0)))
        e.catalog.products += Kit.product(20, "Twarożek zielony", n = Kit.cottage)
        val r = e.executor.execute(ToolCall.AddIngredient("twarożek zielony", Quantity())) as ToolResult.Ok
        assertTrue(r.message, "przypisany" in r.message)
        assertEquals(listOf(20L to 150.0), e.drafts.draft.ingredients.map { it.productId to it.grams }) // bez duplikatu, gramy zachowane
    }

    @Test fun `2 jajka - brak wagi sztuki - pyta raz, zapisuje przy produkcie, potem nie pyta`() = runBlocking {
        val e = Kit.Env()
        val ask = e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)))
        assertTrue(ask is ToolResult.NeedPieceWeight); assertTrue(ask.message.contains("Ile gramów"))
        assertTrue(e.drafts.draft.ingredients.isEmpty())

        assertTrue(e.executor.execute(ToolCall.SetPieceWeight("jajka", 55.0)) is ToolResult.Ok)
        assertEquals(55.0, e.catalog.products.first { it.id == 1L }.pieceWeightG!!, 0.0)

        assertTrue(e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0))) is ToolResult.Ok)
        assertEquals(110.0, e.drafts.draft.ingredients.single().grams, 1e-9) // 2 × 55 g liczy kod
        val again = e.executor.execute(ToolCall.AddIngredient("jajko", Quantity(pieces = 1.0)))
        assertTrue(again is ToolResult.Ok) // nie pyta drugi raz
        // decyzja 98: ta sama pozycja dodana drugi raz to NOWA pozycja (nie suma 165 g); zmiana ilości tylko jawną korektą
        assertEquals(listOf(110.0, 55.0), e.drafts.draft.ingredients.map { it.grams })
    }

    @Test fun `zla waga sztuki i zla ilosc to odrzucenia`() = runBlocking {
        val e = Kit.Env()
        assertTrue(e.executor.execute(ToolCall.SetPieceWeight("jajka", 0.0)) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.SetPieceWeight("jajka", 2500.0)) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.AddIngredient("jajka", grams(0.0))) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.AddIngredient("jajka", grams(-5.0))) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.AddIngredient("jajka", grams(50_000.0))) is ToolResult.Rejected)  // pomyłka
        assertTrue(e.drafts.draft.ingredients.isEmpty())
    }

    @Test fun `znany skladnik bez ilosci trafia do szkicu jako brak ilosci, a nie jest odrzucany`() = runBlocking {
        val e = Kit.Env()
        val r = e.executor.execute(ToolCall.AddIngredient("jajka", Quantity())) as ToolResult.NeedAmount
        assertEquals(1, r.lineIndex); assertEquals(0.0, e.drafts.draft.ingredients.single().grams, 0.0)
        val set = e.executor.execute(ToolCall.ChangeAmount("1", grams(120.0))) as ToolResult.Ok
        assertTrue(set.message.startsWith("Ustawiono ilość")); assertEquals(120.0, e.drafts.draft.ingredients.single().grams, 0.0)
    }

    @Test fun `wykluczenia z Profilu - alergia blokuje produkt i nazwe, takze po odmianie i w nazwie produktu`() = runBlocking {
        val e = Kit.Env(exclusions = listOf(FoodExclusion("alergia", "orzechy")))
        assertTrue(e.executor.execute(ToolCall.AddIngredient("orzechy włoskie", grams(30.0))) is ToolResult.Excluded)
        assertTrue(e.executor.execute(ToolCall.AddIngredient("orzechy laskowe", grams(30.0))) is ToolResult.Excluded) // nieznany w bazie, ale na liście wykluczeń
        assertTrue(e.executor.execute(ToolCall.AddIngredient("masło orzechowe", grams(30.0))) is ToolResult.Excluded)
        assertTrue(e.drafts.draft.ingredients.isEmpty())
        assertTrue(e.executor.execute(ToolCall.AddIngredient("masło extra", grams(30.0))) is ToolResult.Ok) // niezwiązane przechodzi
    }

    @Test fun `wykluczenie dodane po wstawieniu do szkicu blokuje zapis`() = runBlocking {
        val e = Kit.Env()
        e.executor.execute(ToolCall.AddIngredient("masło orzechowe", grams(30.0)))
        e.exclusions = listOf(FoodExclusion("nie jem", "masło orzechowe"))
        val r = e.executor.execute(ToolCall.SaveMeal(MealType.SNACK, null, null))
        assertTrue(r is ToolResult.Rejected); assertTrue(r.message, "wykluczeń" in r.message)
    }

    @Test fun `usuwanie i zmiana ilosci po nazwie i po numerze, niejednoznaczne i brakujace`() = runBlocking {
        val e = Kit.Env()
        run(e, ToolCall.AddIngredient("serek wiejski piątnica", grams(200.0)), ToolCall.AddIngredient("serek wiejski mlekovita", grams(100.0)), ToolCall.AddIngredient("masło extra", grams(50.0)))
        assertTrue(e.executor.execute(ToolCall.RemoveIngredient("serek wiejski")) is ToolResult.Rejected) // pasuje do dwóch
        assertTrue(e.executor.execute(ToolCall.RemoveIngredient("ziemniaki")) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.ChangeAmount("3", grams(80.0))) is ToolResult.Ok)
        assertEquals(80.0, e.drafts.draft.ingredients[2].grams, 0.0)
        assertTrue(e.executor.execute(ToolCall.ChangeAmount("piątnica", grams(250.0))) is ToolResult.Ok)
        assertEquals(250.0, e.drafts.draft.ingredients[0].grams, 0.0)
        assertTrue(e.executor.execute(ToolCall.RemoveIngredient("1")) is ToolResult.Ok)
        assertEquals(2, e.drafts.draft.ingredients.size)
        assertTrue(e.executor.execute(ToolCall.RemoveIngredient("9")) is ToolResult.Rejected)
    }

    @Test fun `co jesli majonez zamiast jajek - roznica z kodu, symulacja nie zmienia szkicu`() = runBlocking {
        val e = Kit.Env()
        run(e, ToolCall.AddIngredient("jajka", grams(100.0)), ToolCall.AddIngredient("ryż", grams(100.0)))
        val before = e.drafts.draft
        val r = e.executor.execute(ToolCall.ReplaceIngredient("jajka", "majonez", grams(100.0), apply = false)) as ToolResult.Simulated
        assertFalse(r.applied); assertEquals(before, e.drafts.draft)
        val d = r.simulation.diff!!
        assertEquals(560.0, d.total.kcal, 1e-9); assertEquals(-11.0, d.total.proteinG, 1e-9); assertEquals(65.0, d.total.fatG, 1e-9)
        assertTrue(r.message, "+560 kcal" in r.message && "−11 g" in r.message && "tylko symulacja" in r.message)
        assertEquals(1060.0, (r.simulation.modified as DishCalculation.Ok).totals.macros.kcal, 1e-9)
    }

    @Test fun `zastosowanie zamiany zmienia szkic, bez ilosci zachowuje gramy`() = runBlocking {
        val e = Kit.Env()
        run(e, ToolCall.AddIngredient("jajka", grams(100.0)), ToolCall.AddIngredient("ryż", grams(100.0)))
        val r = e.executor.execute(ToolCall.ReplaceIngredient("jajka", "majonez", Quantity(), apply = true)) as ToolResult.Simulated
        assertTrue(r.applied)
        assertEquals(listOf(3L to 100.0, 2L to 100.0), e.drafts.draft.ingredients.map { it.productId to it.grams })
    }

    @Test fun `zamiana na nieznany albo wykluczony produkt, albo nieznanego skladnika - bez roznicy`() = runBlocking {
        val e = Kit.Env(exclusions = listOf(FoodExclusion("nie lubię", "majonez")))
        run(e, ToolCall.AddIngredient("jajka", grams(100.0)), ToolCall.AddIngredient("coś dziwnego", grams(30.0)))
        assertTrue(e.executor.execute(ToolCall.ReplaceIngredient("jajka", "majonez", Quantity(), false)) is ToolResult.Excluded)
        assertTrue(e.executor.execute(ToolCall.ReplaceIngredient("jajka", "kefir", grams(100.0), false)) is ToolResult.UnknownProduct)
        assertTrue(e.executor.execute(ToolCall.ReplaceIngredient("dziwnego", "ryż", grams(30.0), false)) is ToolResult.Rejected)
    }

    // ---------- zapis tylko z potwierdzeniem ----------

    private fun withDraft(): Kit.Env = Kit.Env().also { e ->
        runBlocking {
            run(e, ToolCall.AddIngredient("jajka", grams(100.0)), ToolCall.AddIngredient("ryż", grams(100.0)), ToolCall.SetDraft("Jajka z ryżem", null, 4))
        }
    }

    @Test fun `model prosi o zapis posilku bez potwierdzenia - dziennik bez zmian`() = runBlocking {
        val e = withDraft()
        val r = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null))
        assertTrue(r is ToolResult.NeedsConfirmation); assertTrue(r.message, "dziennik jest bez zmian" in r.message && "500 kcal" in r.message)
        assertTrue(e.writer.meals.isEmpty()); assertTrue(e.writer.dishes.isEmpty())
        assertTrue(e.executor.pending() is PendingAction.SaveMeal)
        // kolejne polecenia modelu też niczego nie zapisują
        e.executor.execute(ToolCall.ShowDaySums); e.executor.execute(ToolCall.SearchProduct("ryż"))
        assertTrue(e.writer.meals.isEmpty())
    }

    @Test fun `potwierdzenie z UI zapisuje posilek z typem i gramami, szkic zostaje, prosba wygasa`() = runBlocking {
        val e = withDraft()
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.BREAKFAST, 150.0, null)) as ToolResult.NeedsConfirmation
        val done = e.executor.confirm(ask.pending)
        assertTrue(done is ToolResult.Committed)
        val w = e.writer.meals.single()
        assertEquals(MealType.BREAKFAST, w.type); assertEquals(150.0, w.eaten!!, 0.0); assertEquals("Jajka z ryżem", w.name)
        assertEquals(2, e.drafts.draft.ingredients.size); assertNull(e.executor.pending()) // szkic NIE jest czyszczony po zapisie
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Rejected) // drugi raz tej samej prośby nie zapisze
        assertEquals(1, e.writer.meals.size)
    }

    @Test fun `ten sam szkic mozna zapisac jako inny posilek, ale nie drugi raz jako ten sam`() = runBlocking {
        val e = withDraft()
        val first = e.executor.execute(ToolCall.SaveMeal(MealType.DINNER, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(e.executor.confirm(first.pending) is ToolResult.Committed)
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.DINNER, null, null)) is ToolResult.Rejected) // ten sam typ: blokada
        val second = e.executor.execute(ToolCall.SaveMeal(MealType.SNACK, null, null))                    // inny typ (np. kolacja po obiedzie): wolno
        assertTrue(second.toString(), second is ToolResult.NeedsConfirmation)
        assertTrue(e.executor.confirm((second as ToolResult.NeedsConfirmation).pending) is ToolResult.Committed)
        assertEquals(listOf(MealType.DINNER, MealType.SNACK), e.writer.meals.map { it.type })
    }

    @Test fun `porcje - zjadlem 2 z 4 liczy gramy z wagi dania`() = runBlocking {
        val e = withDraft()
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.DINNER, null, 2.0)) as ToolResult.NeedsConfirmation
        assertEquals(100.0, (ask.pending as PendingAction.SaveMeal).eatenGrams!!, 1e-9)
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.DINNER, null, 5.0)) is ToolResult.Rejected)  // tylko 4 porcje
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.DINNER, 900.0, null)) is ToolResult.Rejected) // więcej niż całe danie
    }

    @Test fun `zmiana szkicu po prosbie unieważnia potwierdzenie`() = runBlocking {
        val e = withDraft()
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        e.executor.execute(ToolCall.ChangeAmount("jajka", grams(300.0)))
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Rejected)
        assertTrue(e.writer.meals.isEmpty())
    }

    @Test fun `anulowanie prosby i potwierdzenie bez prosby`() = runBlocking {
        val e = withDraft()
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        e.executor.cancelPending()
        assertNull(e.executor.pending())
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Rejected)
        assertTrue(e.writer.meals.isEmpty())
    }

    @Test fun `blad zapisu - prosba zostaje i mozna ponowic`() = runBlocking {
        val e = withDraft(); e.writer.ok = false
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Rejected)
        assertEquals(ask.pending, e.executor.pending())
        e.writer.ok = true
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Committed)
    }

    @Test fun `zapis dania - nazwa wymagana, szkic zostaje po zapisie, nieznany produkt blokuje`() = runBlocking {
        val e = Kit.Env()
        run(e, ToolCall.AddIngredient("jajka", grams(100.0)))
        assertTrue(e.executor.execute(ToolCall.SaveDish(null)) is ToolResult.Rejected) // brak nazwy
        val ask = e.executor.execute(ToolCall.SaveDish("Jajka na twardo")) as ToolResult.NeedsConfirmation
        assertTrue(e.writer.dishes.isEmpty())
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Committed)
        assertEquals(listOf("Jajka na twardo"), e.writer.dishes)
        assertEquals(1, e.drafts.draft.ingredients.size)

        e.executor.execute(ToolCall.AddIngredient("coś dziwnego", grams(10.0)))
        val blocked = e.executor.execute(ToolCall.SaveDish("X1")) as ToolResult.Rejected
        assertTrue(blocked.message, "nieznane produkty" in blocked.message)
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.SNACK, null, null)) is ToolResult.Rejected)
    }

    @Test fun `opis prosby uczciwie oznacza niekompletne mikro i przyblizona wage`() = runBlocking {
        val e = Kit.Env()
        run(e, ToolCall.AddIngredient("jajka", grams(100.0)), ToolCall.AddIngredient("majonez", grams(20.0)))
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.SNACK, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(ask.message, "mikro niekompletne" in ask.message && "waga przybliżona" in ask.message)
    }

    @Test fun `pokaz sumy dnia - liczby z dziennika`() = runBlocking {
        val e = Kit.Env(diary = Kit.FakeDiary(DaySums(1800, 120, 60, 200, 25, 4, 1)))
        val r = e.executor.execute(ToolCall.ShowDaySums) as ToolResult.DaySumsResult
        assertTrue(r.message, "1800 kcal" in r.message && "4 wpisów" in r.message && "niekompletne" in r.message)
        assertTrue(Kit.Env().executor.execute(ToolCall.ShowDaySums).message.contains("nic jeszcze"))
    }

    @Test fun `szukanie produktu - trafienie, wieloznacznosc, nieznany`() = runBlocking {
        val e = Kit.Env()
        val kakao = e.executor.execute(ToolCall.SearchProduct("kakao deco morena")) as ToolResult.SearchResults
        assertEquals("Kakao ciemne", kakao.items.first().product.name)
        val mleko = e.executor.execute(ToolCall.SearchProduct("mleko")) as ToolResult.SearchResults
        assertTrue(mleko.items.map { it.product.id }.containsAll(listOf(8L, 9L)))
        assertTrue(e.executor.execute(ToolCall.SearchProduct("pomidor")) is ToolResult.UnknownProduct)
        assertTrue(e.drafts.draft.ingredients.isEmpty()) // wyszukiwanie niczego nie dodaje
    }

    @Test fun `ustawienia szkicu - walidacja wagi i porcji`() = runBlocking {
        val e = Kit.Env()
        assertTrue(e.executor.execute(ToolCall.SetDraft("Omlet", 300.0, 2)) is ToolResult.Ok)
        assertEquals(KitchenDraft("Omlet", emptyList(), 300.0, 2), e.drafts.draft)
        assertTrue(e.executor.execute(ToolCall.SetDraft(null, 0.0, null)) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.SetDraft(null, null, 0)) is ToolResult.Rejected)
        assertTrue(e.executor.execute(ToolCall.SetDraft(null, null, 51)) is ToolResult.Rejected)
        assertEquals("Omlet", e.drafts.draft.name)
    }

    // ---------- po zapisie: stan, brak podwojnego zapisu, cofniecie, nowy szkic ----------

    private suspend fun saveLunch(e: Kit.Env) {
        val ask = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.NeedsConfirmation
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Committed)
    }

    @Test fun `po zapisie posilek jest oznaczony jako zapisany, a drugi zapis tego samego szkicu jest odrzucony`() = runBlocking {
        val e = withDraft()
        assertNull(e.executor.savedMealState())
        saveLunch(e)
        val st = e.executor.savedMealState()!!
        assertEquals(MealType.LUNCH, st.info.mealType); assertTrue(st.matchesDraft)
        // blokada dotyczy tego samego typu posiłku; inny typ (obiad → kolacja) jest dozwolony (zgłoszenie z telefonu 2026-11-23)
        val again = e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) as ToolResult.Rejected
        assertTrue(again.message, "już zapisany" in again.message)
        assertEquals(1, e.writer.meals.size)
    }

    @Test fun `zmiana szkicu po zapisie pozwala zapisac kolejny posilek, a stary zapis da sie jeszcze cofnac`() = runBlocking {
        val e = withDraft()
        saveLunch(e)
        e.executor.execute(ToolCall.ChangeAmount("jajka", grams(50.0)))
        assertFalse(e.executor.savedMealState()!!.matchesDraft)
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.SNACK, null, null)) is ToolResult.NeedsConfirmation)
    }

    @Test fun `cofniecie ostatniego zapisu usuwa wpis przez writera i odblokowuje zapis`() = runBlocking {
        val e = withDraft()
        saveLunch(e)
        assertTrue(e.executor.undoLastMeal() is ToolResult.Ok)
        assertEquals(listOf(1L), e.writer.undone); assertTrue(e.writer.meals.isEmpty())
        assertNull(e.executor.savedMealState())
        assertTrue(e.executor.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null)) is ToolResult.NeedsConfirmation) // znów można zapisać
        assertTrue(e.executor.undoLastMeal() is ToolResult.Rejected) // nie ma czego cofać (druga prośba nie została jeszcze potwierdzona)
    }

    @Test fun `cofniecie bez zapisu albo przy bledzie writera - odrzucone, nic nie znika`() = runBlocking {
        val e = withDraft()
        assertTrue(e.executor.undoLastMeal() is ToolResult.Rejected)
        saveLunch(e)
        e.writer.ok = false
        assertTrue(e.executor.undoLastMeal() is ToolResult.Rejected)
        assertNotNull(e.executor.savedMealState()) // zapis nadal uznany za istniejący
        assertEquals(1, e.writer.meals.size)
    }

    @Test fun `nowy szkic czyści szkic i prosbe, zapis w dzienniku zostaje do cofniecia`() = runBlocking {
        val e = withDraft()
        saveLunch(e)
        e.executor.execute(ToolCall.SaveDish("Jajka z ryżem")) // prośba oczekuje
        assertTrue(e.executor.newDraft() is ToolResult.Ok)
        assertEquals(KitchenDraft(), e.drafts.draft); assertNull(e.executor.pending())
        assertEquals(1, e.writer.meals.size)
        assertNotNull(e.executor.savedMealState()); assertFalse(e.executor.savedMealState()!!.matchesDraft)
        assertTrue(e.executor.undoLastMeal() is ToolResult.Ok)
    }

    @Test fun `zapis dania po zapisie posilku nadal dziala`() = runBlocking {
        val e = withDraft()
        saveLunch(e)
        val ask = e.executor.execute(ToolCall.SaveDish("Jajka z ryżem")) as ToolResult.NeedsConfirmation
        assertTrue(e.executor.confirm(ask.pending) is ToolResult.Committed)
        assertEquals(listOf("Jajka z ryżem"), e.writer.dishes)
    }

    // ---------- wybor z listy (id produktu z UI) ----------

    @Test fun `wybor kandydata po id dodaje dokladnie ten produkt, a wykluczony i nieistniejacy nie`() = runBlocking {
        val e = Kit.Env()
        assertTrue(e.executor.execute(ToolCall.AddIngredient("mleko", grams(200.0), productId = 9L)) is ToolResult.Ok)
        assertEquals(listOf(9L to 200.0), e.drafts.draft.ingredients.map { it.productId to it.grams })
        // produkt o wskazanym id już nie istnieje: traktowany jak nieznany (trafia do szkicu jako NIEZNANY z podaną nazwą, bez wartości)
        assertTrue(e.executor.execute(ToolCall.AddIngredient("cokolwiek", grams(10.0), productId = 999L)) is ToolResult.UnknownProduct)
        assertEquals(listOf<Long?>(9L, null), e.drafts.draft.ingredients.map { it.productId })
        e.exclusions = listOf(FoodExclusion("nie jem", "mleko"))
        assertTrue(e.executor.execute(ToolCall.AddIngredient("mleko", grams(10.0), productId = 8L)) is ToolResult.Excluded)
        assertEquals(2, e.drafts.draft.ingredients.size)
    }

    @Test fun `waga sztuki po id produktu i zamiana na wskazany produkt`() = runBlocking {
        val e = Kit.Env()
        assertTrue(e.executor.execute(ToolCall.SetPieceWeight("jajka", 55.0, productId = 1L)) is ToolResult.Ok)
        assertEquals(55.0, e.catalog.products.first { it.id == 1L }.pieceWeightG!!, 0.0)
        e.executor.execute(ToolCall.AddIngredient("jajka", grams(100.0)))
        val r = e.executor.execute(ToolCall.ReplaceIngredient("jajka", "mleko", grams(100.0), apply = true, newProductId = 8L)) as ToolResult.Simulated
        assertTrue(r.applied); assertEquals(8L, e.drafts.draft.ingredients.single().productId)
    }
}
