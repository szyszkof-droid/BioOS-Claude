package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.*
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class VoiceProductPairTest(private val spoken: String, private val name: String, private val other: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} / {2}")
        fun cases() = listOf(
            arrayOf("20 g masła", "Masło 82%", "Masło orzechowe"),
            arrayOf("100 g masła", "Masło 82%", "Ciasteczka bez masła"),
            arrayOf("szklanka mleka", "Mleko 2%", "Mleko kokosowe"),
            arrayOf("200 ml mleko", "Mleko 2%", "Mleko skondensowane słodzone"),
            arrayOf("100 g łososia", "Łosoś", "Olej z łososia"),
            arrayOf("10 g cukru", "Cukier", "Cola bez cukru"),
            arrayOf("100 g soli", "Sól", "Masło bez soli"),
            arrayOf("100 g jabłka", "Jabłko", "Sok z jabłka"),
            arrayOf("100 ml mleka bez laktozy", "Mleko bez laktozy", "Mleko z laktozą"),
            arrayOf("100 g chleba bez glutenu", "Chleb bez glutenu", "Chleb z glutenem"),
            arrayOf("25 g malin", "Maliny", "Syrop z malin"),
            arrayOf("30 g truskawek", "Truskawki", "Dżem z truskawek"),
            arrayOf("35 g awokado", "Awokado", "Olej z awokado"),
            arrayOf("40 g cebuli", "Cebula", "Sos bez cebuli"),
            arrayOf("45 g czosnku", "Czosnek", "Krem bez czosnku"),
            arrayOf("50 g bananów", "Banany", "Chipsy z bananów"),
            arrayOf("60 g marchwi", "Marchew", "Sok z marchwi"),
            arrayOf("70 g buraków", "Buraki", "Zakwas z buraków"),
            arrayOf("80 g oliwek", "Oliwki", "Pasta z oliwek"),
            arrayOf("90 g sezamu", "Sezam", "Pasta z sezamu"),
            arrayOf("95 g orzechów", "Orzechy", "Baton bez orzechów"),
            arrayOf("15 g daktyli", "Daktyle", "Syrop z daktyli"),
            arrayOf("75 g winogron", "Winogrona", "Olej z pestek winogron"),
            arrayOf("120 g kukurydzy", "Kukurydza", "Mąka z kukurydzy"),
            arrayOf("130 g fasoli", "Fasola", "Pasta z fasoli"),
            arrayOf("140 g soczewicy", "Soczewica", "Chipsy z soczewicy"),
            arrayOf("145 g brokułów", "Brokuły", "Krem z brokułów"),
            arrayOf("150 g tuńczyka", "Tuńczyk", "Pasta z tuńczyka"),
            arrayOf("155 g makreli", "Makrela", "Pasta z makreli"),
            arrayOf("160 g indyka", "Indyk", "Pasztet z indyka"),
            arrayOf("165 g wołowiny", "Wołowina", "Bulion z wołowiny"),
            arrayOf("170 g pieczarek", "Pieczarki", "Zupa z pieczarek"),
            arrayOf("175 g tofu", "Tofu", "Deser z tofu"),
            arrayOf("180 g kapusty", "Kapusta", "Surówka z kapusty"),
            arrayOf("185 g ogórka", "Ogórek", "Sok z ogórka"),
            arrayOf("190 g dyni", "Dynia", "Olej z pestek dyni"),
            arrayOf("195 g kokosa", "Kokos", "Woda z kokosa"),
            arrayOf("200 g pomidorów", "Pomidory", "Sok z pomidorów"),
            arrayOf("11 g kakao", "Kakao", "Napój o smaku kakao"),
            arrayOf("12 g wanilii", "Wanilia", "Cukier o aromacie wanilii"),
            arrayOf("13 g cynamonu", "Cynamon", "Herbata z dodatkiem cynamonu"),
            arrayOf("14 g mięty", "Mięta", "Guma o smaku mięty"),
            arrayOf("16 g bazylii", "Bazylia", "Przyprawa bez bazylii"),
            arrayOf("17 g curry", "Curry", "Sos o smaku curry"),
            arrayOf("18 g miodu", "Miód", "Musztarda bez miodu"),
            arrayOf("19 g pieprzu", "Pieprz", "Marynata bez pieprzu"),
            arrayOf("21 g napoju bez kofeiny", "Napój bez kofeiny", "Napój z kofeiną"),
            arrayOf("22 g jogurtu bez cukru", "Jogurt bez cukru", "Jogurt z cukrem"),
            arrayOf("23 g sosu bez soi", "Sos bez soi", "Sos z soją"),
            arrayOf("24 g makaronu bez jajek", "Makaron bez jajek", "Makaron z jajkami"),
            arrayOf("26 g czekolady bez orzechów", "Czekolada bez orzechów", "Czekolada z orzechami"),
            arrayOf("27 g kefiru", "Kefir", "Napój na bazie kefiru"),
            arrayOf("28 g szpinaku", "Szpinak", "Pierogi z nadzieniem ze szpinaku"),
            arrayOf("29 g ryżu", "Ryż", "Mąka z ryżu")
        )
    }

    private fun checkPair(source: String, reversed: Boolean) = runBlocking {
        val wanted = ProductData(1, name, nutrients = Kit.rice, source = ProductSource.OFF)
        val trap = wanted.copy(id = 2, name = other, source = source)
        val foods = if (reversed) listOf(trap, wanted) else listOf(wanted, trap)
        val rows = DietaVoiceMatcher.parseVoiceItems(spoken)
        val query = spoken.substringAfter(" g ").substringAfter(" ml ").removePrefix("szklanka ")
        val row = DietaVoiceMatcher.matchAll(rows, Kit.FakeCatalog(foods.toMutableList())).single()
        assertTrue("Unexpected pick ${row.product?.name}", row.product == wanted ||
            (row.product == null && wanted in row.localCandidates))
        assertFalse("Identity of $other", ProductSearch.identifies(query, trap))
        assertFalse(AutoPick.best(query, listOf(trap)) is Pick.One)
        assertFalse(ProductResolver.resolve(query, foods, emptyList()) == Resolution.Resolved(trap))
    }

    @Test fun cachedFirst() = checkPair(ProductSource.OFF, false)
    @Test fun cachedLast() = checkPair(ProductSource.OFF, true)
    @Test fun ownFirst() = checkPair(ProductSource.OWN, true)
    @Test fun ownLast() = checkPair(ProductSource.OWN, false)
}

class VoiceIdentityEvidenceTest {
    private val wrong = ProductData(1, "Olej z łososia", brand = "Łosoś", aliases = listOf("łosoś"), nutrients = Kit.rice, source = ProductSource.OWN)
    @Test fun aliasBrandUsageAndPreferenceCannotOverrideDerivative() = runBlocking {
        val catalog = object : Kit.FakeCatalog() {
            override suspend fun previewShared(phrase: String) =
                SharedResolution.Sure(wrong, note = "twoje domyślne", verifiedByIndex = true)
        }
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("łosoś"), catalog).single()
        assertNull(row.product)
        assertFalse(ProductSearch.identifies("łosoś", wrong))
        assertNull(DictationProductChoice.choose("łosoś", listOf(wrong), mapOf(1L to UsageStat(99, 99)), emptyList()))
        assertTrue(ProductSearch.identifies("olej z łososia", wrong))
    }

    @Test fun qualifiersAreDirectional() {
        for ((request, label) in listOf("jogurt z cukrem" to "Jogurt bez cukru", "sok z miąższem" to "Sok bez miąższu",
            "mleko bez laktozy" to "Mleko z laktozą", "sos bez soli" to "Sos z solą")) {
            assertFalse(request, ProductSearch.identifies(request, wrong.copy(name = label)))
            assertTrue(request, ProductSearch.identifies(request, wrong.copy(name = request)))
        }
    }

    @Test fun excludedPercentCannotPromoteUnrequestedSubtypes() = runBlocking {
        for ((request, plain, variant) in listOf(
            Triple("masła", "Masło 82%", "Masło pistacjowe"),
            Triple("mleka", "Mleko 2%", "Mleko w proszku"),
            Triple("śmietany", "Śmietana 18%", "Śmietana wegańska")
        )) {
            val a = wrong.copy(id = 3, name = plain, brand = null, aliases = emptyList(), source = ProductSource.OFF)
            val b = a.copy(id = 4, name = variant, source = ProductSource.OWN)
            val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("50 g $request"),
                Kit.FakeCatalog(mutableListOf(b, a))).single()
            assertNull(request, row.product)
            assertTrue(request, a in row.localCandidates)
        }
    }

    @Test fun ingredientInDescriptionIsNotAnIdentity() {
        for (label in listOf("Baton, składniki: migdały, kakao", "Baton (migdały 30%)", "Baton o smaku migdałów")) {
            assertFalse(label, ProductSearch.identifies("migdały", wrong.copy(name = label, aliases = emptyList())))
        }
    }

    @Test fun unrequestedFlavourOrIngredientCannotBeTheOnlyAutomaticChoice() {
        for ((request, label) in listOf("masło" to "Masło pistacjowe", "mleko" to "Mleko bananowe",
            "masło" to "Masło z orzechów nerkowca", "mleko" to "Mleko z migdałów")) {
            val p = wrong.copy(name = label, aliases = listOf(request), brand = null)
            assertFalse(label, ProductSearch.identifies(request, p))
            assertEquals(label, Pick.None, AutoPick.best(request, listOf(p)))
            assertTrue(label, ProductSearch.identifies(label, p))
        }
    }

    @Test fun sharedProductCannotOverrideAnUnrelatedIdentity() = runBlocking {
        val unrelated = wrong.copy(name = "Kaczka", brand = null, aliases = emptyList())
        val catalog = object : Kit.FakeCatalog(mutableListOf(unrelated)) {
            override suspend fun previewShared(phrase: String) = SharedResolution.Sure(unrelated, verifiedByIndex = true)
            override suspend fun resolveShared(phrase: String) = SharedResolution.Sure(unrelated, note = "twoje domyślne")
        }
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("100 g kaszy"), catalog).single()
        assertNull(row.product)
        val env = Kit.Env(catalog)
        env.executor.execute(ToolCall.AddIngredient("kaszy", Quantity(grams = 100.0)), localOnly = true)
        assertTrue(env.drafts.draft.ingredients.none { it.productId == unrelated.id })
    }

    @Test fun explicitKindsAndAliasesRemainUsable() {
        for (s in listOf("masło orzechowe", "mleko kokosowe", "mleko skondensowane słodzone", "sok z jabłka")) {
            assertTrue(s, ProductSearch.identifies(s, wrong.copy(name = s, aliases = emptyList())))
        }
        assertTrue(ProductSearch.identifies("bakłażan", wrong.copy(name = "Eggplant", aliases = listOf("bakłażan"))))
        assertFalse(ProductSearch.identifies("pomidor", wrong.copy(name = "Ketchup", brand = "Pomidor")))
    }
}
