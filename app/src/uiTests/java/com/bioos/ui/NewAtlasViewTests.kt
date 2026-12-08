package com.bioos.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.domain.strength.AtlasList
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.ui.newui.databaseMuscleRoles
import com.bioos.domain.strength.MuscleRole
import com.bioos.domain.strength.ExerciseRef
import com.bioos.ui.newui.AtlasActions
import com.bioos.ui.newui.ExercisePhotoUi
import com.bioos.ui.newui.AtlasPanelUi
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewAtlasView
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plansza „Atlas ćwiczeń” (3.2, Compose): lista (katalog na górze, pełna baza jako druga sekcja), dolny panel szczegółów, zamienniki, gwiazdka, „Użyj w treningu”, offline. */
@RunWith(AndroidJUnit4::class)
class NewAtlasViewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    private val bench = ExerciseCatalog.get("bench_bb")!!
    private val squat = ExerciseCatalog.get("squat_bb")!!
    private val dbEntry = FreeDbExerciseEntry("Dumbbell_Row", "Dumbbell Row", "lats", "dumbbell", listOf("Dumbbell_Row/0.jpg", "Dumbbell_Row/1.jpg"), listOf("Hold a dumbbell.", "Pull to your hip."))

    private fun actions() = AtlasActions(
        onBack = { events += "wstecz" }, onQuery = { events += "szukaj:$it" },
        onSelectCatalog = { events += "katalog:${it.id}" }, onSelectDb = { events += "baza:${it.id}" }, onClosePanel = { events += "zamknij" },
        onToggleFavorite = { events += "ulubione:${it.key}" }, onUse = { events += "uzyj:${it.name}" }, onVideo = { events += "wideo:${it.name}" }, onSpeak = { events += "czytaj:${it.id}" }
    )

    private fun panelFor(e: com.bioos.domain.strength.Exercise, favorite: Boolean = false, message: String? = null, loading: Boolean = false, bitmaps: List<Bitmap> = emptyList()) =
        AtlasPanelUi(ExerciseRef.of(e), e, "Baza Free-Exercise-DB: Barbell Bench Press • Sprzęt: barbell", message, loading, bitmaps, emptyList(), AtlasList.alternativesOf(e), favorite)

    private fun show(
        catalog: List<com.bioos.domain.strength.Exercise> = listOf(bench, squat), db: List<FreeDbExerciseEntry> = emptyList(), dbHint: String? = null,
        favorites: Set<String> = emptySet(), selectedKey: String? = null, panel: AtlasPanelUi? = null, query: String = ""
    ) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewAtlasView(query, catalog, db, dbHint, favorites, selectedKey, panel, thumbPath = { null }, loadThumb = { null }, actions = actions())
        }
    }

    @Test fun listaMaKatalogNaGorzeIPelnaBazeJakoDrugaSekcje() {
        show(db = listOf(dbEntry), query = "row")
        rule.onNodeWithTag("atlas_screen").assertIsDisplayed()
        rule.onNodeWithTag("atlas_catalog_row_bench_bb").assertIsDisplayed(); rule.onNodeWithTag("atlas_catalog_row_squat_bb").assertIsDisplayed()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("atlas_db_row_Dumbbell_Row"))
        rule.onNodeWithTag("atlas_db_row_Dumbbell_Row").assertIsDisplayed()
    }

    @Test fun wyborWynikuIWpisywanieNazwyPrzekazujaZmiany() {
        show(db = listOf(dbEntry), query = "row")
        rule.onNodeWithTag("atlas_catalog_row_squat_bb").performClick()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("atlas_db_row_Dumbbell_Row")); rule.onNodeWithTag("atlas_db_row_Dumbbell_Row").performClick()
        rule.onNodeWithTag("atlas_search").performTextReplacement("rows")
        assertEquals(listOf("katalog:squat_bb", "baza:Dumbbell_Row", "szukaj:rows"), events)
    }

    @Test fun filtryLaczaGrupeISprzetWObuBazachAnulowanieICzyszczenie() {
        val row = ExerciseCatalog.get("row_db")!!
        show(catalog = listOf(bench, row), db = listOf(dbEntry))
        fun sheet() = rule.onNodeWithTag("atlas_filters").performClick()
        fun tap(label: String) = rule.onNodeWithText(label).performScrollTo().performClick()
        sheet()
        tap("Plecy")
        tap("Hantle")
        rule.onNodeWithTag("atlas_apply").assertTextEquals("Zastosuj · wyniki: 2").performClick()
        rule.onNodeWithTag("atlas_catalog_row_row_db").assertExists()
        rule.onNodeWithTag("atlas_db_row_Dumbbell_Row").assertExists()
        rule.onNodeWithTag("atlas_catalog_row_bench_bb").assertDoesNotExist()
        sheet()
        tap("Wyczyść filtry")
        rule.onNodeWithText("Anuluj").performClick()
        rule.onNodeWithTag("atlas_filters").assertTextEquals("Filtry Atlasu · 2")
        sheet()
        tap("Wyczyść filtry")
        rule.onNodeWithTag("atlas_apply").performClick()
        rule.onNodeWithTag("atlas_catalog_row_bench_bb").assertExists()
    }

    @Test fun podpowiedzZBazyJestWidocznaIPustyKatalogMaKomunikat() {
        show(catalog = emptyList(), dbHint = "Baza ćwiczeń jest niedostępna (brak internetu?). Katalog i opisy działają offline.")
        rule.onNodeWithTag("atlas_catalog_empty").assertIsDisplayed()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("atlas_db_hint")); rule.onNodeWithTag("atlas_db_hint").assertTextContains("brak internetu", substring = true)
    }

    @Test fun dolnyPanelPokazujeOpisWskazowkiZamiennikiIPrzyciski() {
        val alt = AtlasList.alternativesOf(bench).first()
        show(selectedKey = bench.id, panel = panelFor(bench))
        rule.onNodeWithTag("atlas_panel").assertIsDisplayed()
        rule.onNodeWithTag("atlas_panel_title").assertTextEquals(bench.namePl)
        rule.onNodeWithTag("atlas_panel_meta").assertTextContains("powtórzenia", substring = true)
        rule.onNodeWithTag("atlas_cue_0").assertTextContains(bench.cues.first(), substring = true)
        rule.onNodeWithTag("atlas_speak").performClick()
        rule.onNodeWithTag("atlas_alt_${alt.id}").performScrollTo().performClick()
        rule.onNodeWithTag("atlas_fav").performClick(); rule.onNodeWithTag("atlas_video").performScrollTo().performClick(); rule.onNodeWithTag("atlas_use").performClick(); rule.onNodeWithTag("atlas_close").performScrollTo().performClick()
        assertEquals(listOf("czytaj:${bench.id}", "katalog:${alt.id}", "ulubione:${bench.id}", "wideo:${bench.namePl}", "uzyj:${bench.namePl}", "zamknij"), events)
    }

    @Test fun gwiazdkaPokazujeStanUlubionych() {
        show(favorites = setOf(bench.id), selectedKey = bench.id, panel = panelFor(bench, favorite = true))
        rule.onNodeWithTag("atlas_fav").assertIsDisplayed()
    }

    @Test fun brakInternetuWPanelu_komunikatAleOpisIWskazowkiDzialajaOffline() {
        show(selectedKey = bench.id, panel = panelFor(bench, message = "Nie udało się wczytać bazy zdjęć (brak internetu?). Opisy ćwiczeń działają offline."))
        rule.onNodeWithTag("atlas_message").assertTextContains("brak internetu", substring = true)
        rule.onNodeWithTag("atlas_cue_0").assertIsDisplayed(); rule.onNodeWithTag("atlas_photo").assertDoesNotExist()
    }

    @Test fun ladowanieZdjecPokazujePlaceholder() {
        show(selectedKey = bench.id, panel = panelFor(bench, loading = true))
        rule.onNodeWithTag("atlas_loading").assertIsDisplayed()
    }

    @Test fun zdjeciaWPanelu_dwieFazyMajaPrzelacznikAnimacji() {
        val bmps = listOf(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        show(selectedKey = bench.id, panel = panelFor(bench, bitmaps = bmps))
        rule.onNodeWithTag("atlas_photo").assertIsDisplayed(); rule.onNodeWithTag("atlas_photo_toggle").assertTextEquals("Animacja: WŁ").performClick()
        rule.onNodeWithTag("atlas_photo_toggle").assertTextEquals("Pokaż obok siebie")
    }

    @Test fun cwiczenieSpozaKatalogu_opisAngielskiZBazyBezZamiennikow() {
        val ref = ExerciseRef(null, "Dumbbell Row")
        val p = AtlasPanelUi(ref, null, null, null, false, emptyList(), dbEntry.instructionsEn, emptyList(), false)
        show(selectedKey = null, panel = p)
        rule.onNodeWithTag("atlas_panel_title").assertTextEquals("Dumbbell Row"); rule.onNodeWithTag("atlas_use").performClick()
        assertEquals(listOf("uzyj:Dumbbell Row"), events)
    }

    @Test fun atlasGrupujeMiesnieZBazyBezPodwojnegoNaliczania() {
        val roles = databaseMuscleRoles(dbEntry.copy(primaryMuscles = "middle back, lats",
            secondaryMuscles = listOf("lower back", "biceps")))
        assertEquals(mapOf("Plecy" to MuscleRole.PRIMARY, "Biceps" to MuscleRole.ASSISTING), roles)
        val ref = ExerciseRef(null, dbEntry.name)
        show(panel = AtlasPanelUi(ref, null, null, null, false, emptyList(), emptyList(), emptyList(), false,
            muscleRoles = roles, completedSets = 3))
        rule.onNodeWithContentDescription("Plecy · Główna · 100% · serie przeliczeniowe: 3").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Biceps · Pomocnicza · 50% · serie przeliczeniowe: 1,5").performScrollTo().assertIsDisplayed()
    }

    @Test fun usuniecieZdjeciaWymagaPotwierdzenia() {
        val ref = ExerciseRef(null, "Skos 30°")
        val photo = ExercisePhotoUi(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888),
            busy = false, error = false, choose = {}, remove = { events += "usunięto" })
        show(selectedKey = ref.key, panel = AtlasPanelUi(ref, null, null, null, false, emptyList(),
            emptyList(), emptyList(), false, startPhoto = photo, endPhoto = ExercisePhotoUi(photo.image, false, false, {}, { events += "usunięto koniec" })))
        rule.onNodeWithContentDescription("Usuń zdjęcie · Początek ruchu").performScrollTo().performClick()
        rule.onNodeWithText("Anuluj").performClick()
        assertEquals(emptyList<String>(), events)
        rule.onNodeWithContentDescription("Usuń zdjęcie · Początek ruchu").performScrollTo().performClick()
        rule.onNodeWithText("Usuń").performClick()
        assertEquals(listOf("usunięto"), events)
        rule.onNodeWithContentDescription("Usuń zdjęcie · Koniec ruchu").performScrollTo().performClick()
        rule.onNodeWithText("Usuń").performClick()
        assertEquals(listOf("usunięto", "usunięto koniec"), events)
    }

    @Test fun powrotWolaWstecz() { show(); rule.onNodeWithTag("atlas_back").performClick(); assertEquals(listOf("wstecz"), events) }
}
