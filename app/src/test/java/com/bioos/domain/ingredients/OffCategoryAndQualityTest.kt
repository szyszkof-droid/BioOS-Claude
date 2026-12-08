package com.bioos.domain.ingredients

import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductCategories
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regresja (decyzja użytkownika 2026-11-23): (1) kategoria po `categories_tags` OFF, nie po tekście nazwy — „cola” (napój) nie trafia w żelki cola (Zozole),
 * (2) rekord z ostrzeżeniem jakości nigdy nie jest „pewny”, (3) produkt OFF bez marki we frazie nie jest „pewny”, gdy baza referencyjna też ma kandydata.
 */
class OffCategoryAndQualityTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }

    private var nextId = 1L
    private fun off(name: String, brand: String?, kcal: Double, vararg cats: String, note: String? = null) = ProductData(
        id = nextId++, name = name, brand = brand, barcode = "59${nextId}", nutrients = Nutrients100(kcal, 0.0, 0.0, kcal / 4), source = ProductSource.OFF, confirmed = false,
        categories = cats.toList(), qualityNote = note
    )
    private fun ref(name: String) = ProductData(id = nextId++, name = name, nutrients = Nutrients100(60.0, 3.0, 3.0, 5.0), source = ProductSource.USDA)

    private val colaDrink = off("Cola", "Coca-Cola", 42.0, "en:beverages", "en:carbonated-drinks", "en:sodas", "en:colas")
    private val sprite = off("Sprite", "Coca-Cola", 19.0, "en:beverages", "en:carbonated-drinks", "en:sodas", "en:lemon-sodas")
    private val gummyCola = off("Hello zelo cola", "Zozole", 365.0, "en:snacks", "en:sweet-snacks", "en:confectioneries", "en:candies", "en:gummi-candies")
    private val gummyColaNamed = off("Żelki cola", "Haribo", 340.0, "en:snacks", "en:sweet-snacks", "en:confectioneries", "en:candies", "en:gummi-candies")

    private fun idx(vararg p: ProductData) = IngredientRecognizer(morph).index(p.toList(), emptyMap())
    private fun names(d: Decision): List<String> = when (d) { is Decision.Sure -> listOf(d.product.name); is Decision.Choose -> d.options.map { it.name }; Decision.Unknown -> emptyList() }

    @Test fun `cola jako napoj nie trafia w zelki cola`() {
        val d = idx(colaDrink, gummyCola, gummyColaNamed, sprite).decide("cola")
        assertFalse("żelki w wynikach dla frazy 'cola': ${names(d)}", names(d).any { "zel" in com.bioos.domain.products.PolishText.fold(it) })
        assertTrue("fraza 'cola' ma wskazać napój: ${names(d)}", "Cola" in names(d))
    }

    @Test fun `tylko zelki cola w bazie to dla frazy cola nieznany a nie zelki`() {
        assertEquals(Decision.Unknown, idx(gummyCola, gummyColaNamed).decide("cola"))
    }

    @Test fun `sprite to napoj a nie slodycze`() {
        val d = idx(colaDrink, sprite, gummyCola).decide("sprite")
        assertEquals(listOf("Sprite"), names(d))
    }

    @Test fun `zelki cola to slodycze a nie napoj`() {
        val d = idx(colaDrink, sprite, gummyColaNamed).decide("żelki cola")
        assertTrue("oczekiwano żelków: ${names(d)}", names(d).isNotEmpty() && names(d).all { "zel" in com.bioos.domain.products.PolishText.fold(it) })
        assertFalse(names(d).contains("Cola"))
    }

    @Test fun `kategoria idzie po tagach, nie po nazwie - produkt bez tagow nie jest wykluczany`() {
        assertTrue(ProductCategories.compatible(listOf("cola"), emptyList()))
        assertFalse(ProductCategories.compatible(listOf("cola"), listOf("en:candies", "en:gummi-candies")))
        assertTrue(ProductCategories.compatible(listOf("cola"), listOf("en:beverages", "en:colas")))
        assertTrue(ProductCategories.compatible(listOf("zelki", "cola"), listOf("en:gummi-candies")))
        assertFalse(ProductCategories.compatible(listOf("zelki", "cola"), listOf("en:colas", "en:sodas")))
        assertTrue("fraza bez słów napojowych/słodyczowych nie jest ograniczana", ProductCategories.compatible(listOf("mleko"), listOf("en:milks")))
    }

    @Test fun `rekord z ostrzezeniem jakosci nigdy nie jest pewny`() {
        val flagged = off("Jogurt naturalny", "Xyz", 60.0, "en:yogurts", note = DataQuality.NOTE_OFF_FLAGGED)
        val d = idx(flagged).decide("jogurt naturalny Xyz")
        assertTrue("rekord z ostrzeżeniem nie może być auto: ${names(d)}", d is Decision.Choose)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, ((d as Decision.Choose).options.single()).qualityNote)
    }

    @Test fun `rekord z ostrzezeniem jest za rekordem bez ostrzezenia`() {
        val flagged = off("Jogurt naturalny", "Xyz", 60.0, "en:yogurts", note = DataQuality.NOTE_OFF_FLAGGED)
        val clean = off("Jogurt naturalny", "Abc", 62.0, "en:yogurts")
        val d = idx(flagged, clean).decide("jogurt naturalny")
        assertTrue("rekord bez ostrzeżenia wygrywa: ${names(d)}", d is Decision.Sure && (d as Decision.Sure).product.id == clean.id)
    }

    @Test fun `OFF bez marki we frazie przy kandydacie referencyjnym jest do wyboru, z marka pewny`() {
        val off = off("Mleko", "Łaciate", 60.0, "en:milks")
        val usda = ref("Mleko pełne UHT")
        val generic = idx(off, usda).decide("mleko")
        assertTrue("fraza ogólna: OFF tylko do wyboru, jest ${names(generic)}", generic is Decision.Choose && (generic as Decision.Choose).options.any { it.source == ProductSource.OFF })
        val branded = idx(off, usda).decide("mleko łaciate")
        assertTrue("fraza z marką: OFF pewny, jest ${names(branded)}", branded is Decision.Sure && (branded as Decision.Sure).product.id == off.id)
    }

    @Test fun `specjalnosc bez kandydata referencyjnego zostaje pewna`() {
        val special = off("Kajzerka podlaska", "Piekarnia", 270.0, "en:breads")
        val d = idx(special, ref("Mleko pełne UHT")).decide("kajzerka podlaska")
        assertTrue("specjalność bez kandydata referencyjnego: ${names(d)}", d is Decision.Sure)
    }
}
