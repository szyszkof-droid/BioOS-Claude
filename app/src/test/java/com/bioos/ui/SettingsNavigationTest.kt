package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.data.profile.ProfileState
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi",
    instrumentedPackages = ["androidx.security.crypto"], shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun otwarcieUstawienOddzielnyZapisProfiluIProgówOrazAnulowanieEksportu() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        val original = validProfile()
        runBlocking(Dispatchers.IO) { app.profileRepository.save(original) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Profil i sprzęt").fetchSemanticsNodes().isNotEmpty() }
        capture()
        fun open(title: String) { rule.onNodeWithText(title).performScrollTo().performClick() }
        fun back() { rule.onNodeWithContentDescription("Wstecz").performClick() }
        fun field(label: String) = rule.onNode(hasText(label) and hasSetTextAction())
        open("Profil i sprzęt")
        field("Wiek").performTextReplacement("39")
        back()
        open("Tętno i kalorie")
        val initial = app.configRepository.config.value
        field("Dolny próg zakresu cardio").performTextReplacement("150")
        field("Górny próg zakresu cardio").performTextReplacement("120")
        open("Zapisz ustawienia")
        rule.onNodeWithText("! Górny próg", substring = true).assertExists()
        assertEquals(initial, app.configRepository.config.value)
        field("Dolny próg zakresu cardio").performTextReplacement("108")
        open("Zapisz ustawienia")
        assertEquals(108, app.configRepository.config.value.zone2MinBpm)
        assertEquals(original.ageYears, (app.profileRepository.state.value as ProfileState.Ready).profile.ageYears)
        back()
        open("Profil i sprzęt")
        field("Wiek").assertTextContains("39")
        rule.onNodeWithText("Zapisz profil").performClick()
        rule.waitUntil(10_000) { (app.profileRepository.state.value as? ProfileState.Ready)?.profile?.ageYears == 39 }
        back()
        open("Kopia zapasowa i eksport")
        open("Eksportuj bazę produktów")
        rule.onNodeWithText("Plik szyfrowany · .bioosenc").performClick()
        rule.onNodeWithText("Wybierz miejsce zapisu").assertIsNotEnabled()
        rule.onNodeWithText("Anuluj").performClick()
        rule.onNodeWithText("Eksportuj bazę produktów").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        open("Modele AI i prywatność")
        rule.onNodeWithText("Jakie dane idą do AI?").assertExists()
        back()
        open("Powiadomienia i przypomnienia")
        rule.onNodeWithContentDescription("Niedzielne przypomnienie o pomiarach").assertExists()
        back()
        open("Pomiary ciała")
        rule.onNodeWithTag("body_save").assertExists()
    }

    @Test fun zmianaSprzetuICeluWalidujeCalyProfilPrzedZapisem() {
        val app = rule.activity.application as BioOsApp
        val original = validProfile()
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(original) }
        app.configRepository.updateConfig(app.configRepository.config.value.copy(calorieAdjustmentKcal = 125))
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        rule.onNodeWithText("Profil i sprzęt").performClick()
        val save = rule.onNodeWithTag("profile_save")
        save.assertIsDisplayed().assertIsNotEnabled()
        capture("profil-sprzet-compose")
        val list = rule.onNodeWithTag("profile_sections")
        fun section(title: String) {
            list.performScrollToNode(hasText(title))
            rule.onNodeWithText(title).performClick()
        }
        fun field(label: String) = rule.onNode(hasText(label) and hasSetTextAction())
        section("Sprzęt i ograniczenia")
        rule.onNodeWithText("Hantle").performScrollTo().performClick()
        section("Tętno maksymalne")
        val hr = field("HRmax (bpm, opcjonalnie — puste = wzór z wieku)")
        hr.performScrollTo().performTextReplacement("50")
        save.assertIsNotEnabled()
        section("! Tętno maksymalne")
        rule.onNodeWithTag("profile_issue").performClick()
        hr.performScrollTo().performTextReplacement("180")
        section("Cel żywieniowy")
        rule.onNodeWithText("Redukcja").performScrollTo().performClick()
        field("Waga docelowa w kg (opcjonalnie)").performScrollTo().performTextReplacement("74,5")
        field("Tempo zmiany masy (kg/tydz.)").performScrollTo().performTextReplacement("0,4")
        assertEquals(original, (app.profileRepository.state.value as ProfileState.Ready).profile)
        save.assertIsEnabled().performClick()
        val expected = original.copy(equipment = com.bioos.domain.profile.Equipment.DUMBBELLS, hrMaxBpm = 180,
            goal = com.bioos.domain.profile.Goal.CUT, targetWeightKg = 74.5f, paceKgPerWeek = 0.4f)
        rule.waitUntil(10_000) {
            (app.profileRepository.state.value as? ProfileState.Ready)?.profile == expected &&
                app.configRepository.config.value.calorieAdjustmentKcal == null
        }
        save.assertIsNotEnabled()
    }

    @Test fun zmianaHrmaxPrzeliczaPodgladAZapisProgówWymagaPotwierdzenia() {
        val app = rule.activity.application as BioOsApp
        val profile = validProfile().copy(sex = com.bioos.domain.profile.Sex.FEMALE, hrMaxBpm = null)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(profile) }
        val initial = app.configRepository.config.value.copy(restingBpm = 60, zone2MinBpm = 101, zone2MaxBpm = 119)
        app.configRepository.updateConfig(initial)
        app.newUi.set(true)
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        fun open(label: String) = rule.onNodeWithText(label).performScrollTo().performClick()
        fun field(label: String) = rule.onNode(hasText(label) and hasSetTextAction())
        fun back() = rule.onNodeWithContentDescription("Wstecz").performClick()
        fun saveMax(value: Int?) {
            rule.onNodeWithTag("profile_save").performClick()
            rule.waitUntil(10_000) { (app.profileRepository.state.value as? ProfileState.Ready)?.profile == profile.copy(hrMaxBpm = value) }
            back()
        }
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        open("Tętno i kalorie")
        rule.onNodeWithText("wzór Gulati", substring = true).assertExists()
        capture("strefy-tetna-compose")
        open("Edytuj HRmax w profilu")
        field("HRmax (bpm, opcjonalnie — puste = wzór z wieku)").performTextReplacement("190")
        saveMax(190)
        rule.onNodeWithText("190 bpm").assertExists()
        val resting = field("Tętno spoczynkowe")
        resting.performTextReplacement("190")
        rule.onNodeWithText("Użyj wyliczonych progów").assertIsNotEnabled()
        resting.performTextReplacement("70")
        val (low, high) = com.bioos.domain.cardio.HeartRateZones.zone2Karvonen(profile.ageYears, 70, 190, profile.sex)
        rule.onNodeWithText("$low–$high bpm").assertExists()
        field("Dolny próg zakresu cardio").assertTextContains("101")
        open("Użyj wyliczonych progów")
        field("Dolny próg zakresu cardio").assertTextContains(low.toString())
        field("Górny próg zakresu cardio").assertTextContains(high.toString())
        assertEquals(initial, app.configRepository.config.value)
        open("Zapisz ustawienia")
        val saved = initial.copy(restingBpm = 70, zone2MinBpm = low, zone2MaxBpm = high)
        assertEquals(saved, app.configRepository.config.value)
        open("Edytuj HRmax w profilu")
        rule.onNodeWithText("Użyj wzoru z wieku").performScrollTo().performClick()
        saveMax(null)
        rule.onNodeWithText("wzór Gulati", substring = true).assertExists()
        assertEquals(saved, app.configRepository.config.value)
    }

    @Test fun harmonogramyZachowujaOsobneUstawieniaAPowiadomienieTestoweNieWlaczaAlarmu() {
        val app = rule.activity.application as BioOsApp
        val morning = com.bioos.reminder.MorningReminder
        val sunday = com.bioos.reminder.CheckInReminder
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        org.robolectric.Shadows.shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        morning.setMinuteOfDay(app, 7 * 60 + 15)
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        rule.onNodeWithText("Powiadomienia i przypomnienia").performScrollTo().performClick()
        rule.onNodeWithTag("morning_reminder_time").assertTextContains("07:15", substring = true)
        val daily = rule.onNodeWithTag("morning_reminder_switch")
        val weekly = rule.onNodeWithContentDescription("Niedzielne przypomnienie o pomiarach")
        daily.assertIsOff()
        weekly.assertIsOff()
        capture("powiadomienia-compose")
        daily.performScrollTo().performClick()
        rule.onNodeWithTag("morning_reminder_next").assertExists()
        assertEquals(true, morning.settings(app).enabled)
        assertEquals(false, sunday.status(app).enabled)
        weekly.performScrollTo().performClick()
        assertEquals(true, sunday.status(app).enabled)
        daily.performScrollTo().performClick()
        assertEquals(false, morning.settings(app).enabled)
        weekly.assertIsOn().performScrollTo().performClick()
        rule.onNodeWithText("Powiadomienie teraz").performScrollTo().performClick()
        rule.onNodeWithText("Wysłano testowe powiadomienie.").assertExists()
        assertEquals(false, sunday.status(app).enabled)
        assertEquals(com.bioos.domain.reminder.ReminderPlanner.TestState.None, sunday.testState(app))
        rule.onNodeWithText("Testowy alarm za 2 minuty").performScrollTo().performClick().assertIsNotEnabled()
        rule.onNodeWithText("Do alarmu testowego:", substring = true).assertExists()
    }

    @Test fun kopiaPrzechodziPrzezWyborPlikuWObuFormatachIPonawiaImportPoBlednymHasle() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        org.robolectric.Shadows.shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.ACTIVITY_RECOGNITION)
        val folder = org.junit.rules.TemporaryFolder().apply { create() }
        try {
            var source: File? = null
            val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
                override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int,
                        contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I,
                        options: androidx.core.app.ActivityOptionsCompat?) {
                        val intent = contract.createIntent(app, input)
                        val file = when (intent.action) {
                            android.content.Intent.ACTION_CREATE_DOCUMENT -> File(folder.root,
                                requireNotNull(intent.getStringExtra(android.content.Intent.EXTRA_TITLE))).also { source = it }
                            android.content.Intent.ACTION_OPEN_DOCUMENT -> requireNotNull(source)
                            else -> error("Nieoczekiwana akcja: ${intent.action}")
                        }
                        dispatchResult(requestCode, android.app.Activity.RESULT_OK, android.content.Intent().setData(android.net.Uri.fromFile(file)))
                    }
                }
            }
            rule.setContent {
                androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) {
                    BioThemeSwitch(app.newUi) { BioOsMainApp(app) }
                }
            }
            fun click(label: String) = rule.onNodeWithText(label).performScrollTo().performClick()
            fun waitText(prefix: String) = rule.waitUntil(15_000) {
                rule.onAllNodesWithText(prefix, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            fun password(value: String) = rule.onNode(hasText("Hasło") and hasSetTextAction()).performTextReplacement(value)
            rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
            click("Kopia zapasowa i eksport")
            capture("kopia-produktow-compose")
            click("Eksportuj bazę produktów")
            click("Wybierz miejsce zapisu")
            waitText("Zapisano bazę produktów")
            assertEquals("json", source!!.extension)
            assertEquals(com.bioos.domain.micro.ProductsFile.FORMAT, org.json.JSONObject(source!!.readText()).getString("format"))
            click("Importuj bazę produktów")
            waitText("Import: dodano")
            click("Eksportuj bazę produktów")
            click("Plik szyfrowany · .bioosenc")
            rule.onNodeWithText("Wybierz miejsce zapisu").assertIsNotEnabled()
            password("testowe-haslo")
            click("Wybierz miejsce zapisu")
            waitText("Zapisano bazę produktów")
            assertEquals("bioosenc", source!!.extension)
            assertEquals(true, com.bioos.domain.micro.ProductsCrypto.isEncrypted(source!!.readBytes()))
            click("Importuj bazę produktów")
            waitText("Plik jest zaszyfrowany")
            password("inne-haslo")
            click("Importuj")
            waitText("Błędne hasło")
            password("testowe-haslo")
            click("Importuj")
            waitText("Import: dodano")
        } finally {
            folder.delete()
        }
    }

    @Test fun modeleIKluczeSąOddzielneDlaDostawcówAPrywatnoscPokazujeZapasowyGroq() {
        val app = rule.activity.application as BioOsApp
        val repo = app.configRepository
        val groq = com.bioos.core.config.AiProvider.GROQ
        val gemini = com.bioos.core.config.AiProvider.GEMINI
        repo.updateConfig(repo.config.value.copy(aiProvider = groq))
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        fun click(label: String) = rule.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        click("Modele AI i prywatność")
        capture("modele-ai-compose")
        val test = rule.onNodeWithText("Testuj połączenie")
        test.assertIsNotEnabled()
        rule.onNodeWithText("Pobierz modele z konta").assertIsNotEnabled()
        click("Edytuj · Klucz dostawcy")
        rule.onNode(hasText("Klucz dostawcy") and hasSetTextAction()).performTextReplacement(" gsk_test ")
        assertEquals("gsk_test", repo.getApiKey(groq))
        rule.onNodeWithText("Pobierz modele z konta").assertIsEnabled()
        test.assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction() and hasText("Nowa nazwa modelu"))[0].performScrollTo().performTextReplacement("model-testowy")
        rule.onAllNodesWithText("Dodaj")[0].performScrollTo().performClick()
        assertEquals("model-testowy", repo.config.value.modelFor(groq))
        test.assertIsEnabled()
        click(gemini.displayName)
        test.assertIsNotEnabled()
        rule.onAllNodes(hasText("Klucz dostawcy") and hasSetTextAction()).assertCountEquals(0)
        rule.onNodeWithText("Zapisany jest klucz zapasowy Groq", substring = true).assertExists()
        click("Jakie dane idą do AI?")
        rule.onNodeWithText("Pola JSON dla trenera AI", substring = true).assertExists()
        click("Ukryj zakres danych")
        click("Edytuj · Klucz zapasowy Groq")
        rule.onNode(hasText("Klucz zapasowy Groq") and hasSetTextAction()).performTextClearance()
        assertEquals("gsk_test", repo.getApiKey(groq))
        rule.onNodeWithText("Usunąć zapisany klucz API?").assertExists()
        rule.onNodeWithText("Usuń klucz").performClick()
        assertEquals("", repo.getApiKey(groq))
        assertEquals(gemini, repo.config.value.aiProvider)
        click(groq.displayName)
        assertEquals("model-testowy", repo.config.value.activeModelName())
        test.assertIsNotEnabled()
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun ustawieniaGlosuRozdzielajaZapisLektoraOdZmianWKuchni() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        val original = app.configRepository.config.value
        val kitchen = app.voiceSettings.state.value
        // Room may finish on arch_disk_io. Use the activity's lifecycle and UI
        // dispatcher so the test frame clock cannot measure this tree on that thread.
        rule.runOnUiThread {
            val activity = rule.activity
            val parent = activity.window.decorView.createLifecycleAwareWindowRecomposer(lifecycle = activity.lifecycle)
            activity.setContent(parent) { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        }
        fun click(label: String) = rule.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        click("Głos i mikrofon")
        val save = rule.onNodeWithText("Zapisz ustawienia lektora")
        save.assertIsNotEnabled()
        capture("glos-mikrofon-compose")
        click("Komunikaty głosowe")
        save.assertIsEnabled()
        click("Rozpoznawanie mowy")
        click("Whisper w Groq")
        rule.onNode(hasSetTextAction() and hasText("Nazwa modelu Whisper", substring = true)).performTextReplacement(" model-test ")
        assertEquals("model-test", app.voiceSettings.state.value.groqSttModel)
        assertEquals(com.bioos.domain.voice.SttSource.GROQ_WHISPER, app.voiceSettings.state.value.sttSource)
        click("Moje słowa")
        rule.onNode(hasSetTextAction() and hasText("Marka lub nazwa")).performScrollTo().performTextReplacement("Kardamon")
        click("Dodaj")
        assertEquals(true, app.myWords.words.value.any { it.equals("Kardamon", ignoreCase = true) })
        click("Diagnostyka mikrofonu")
        rule.onNodeWithContentDescription("Tryb diagnostyczny mikrofonu").performScrollTo().performClick()
        assertEquals(!kitchen.diagnostics, app.voiceSettings.state.value.diagnostics)
        assertEquals(kitchen.consentGiven, app.voiceSettings.state.value.consentGiven)
        assertEquals(original, app.configRepository.config.value)
        save.performScrollTo().performClick()
        assertEquals(original.copy(voicePromptsEnabled = !original.voicePromptsEnabled), app.configRepository.config.value)
        save.assertIsNotEnabled()
    }

    @Test fun preferencjeProduktowOdswiezajaPropozycjeIZapamietujaDecyzjeOnline() {
        val app = rule.activity.application as BioOsApp
        val profile = validProfile()
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) {
            app.profileRepository.save(profile)
            repeat(2) {
                app.correctionLog.record(com.bioos.domain.quality.CorrectionContext.IMPORT, "masło",
                    com.bioos.domain.quality.OriginalStatus.CHOOSE, null, null, com.bioos.domain.quality.ChosenKind.PRODUCT,
                    chosenRef = "U123", chosenName = "Masło extra")
            }
        }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        fun click(label: String) = rule.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
        fun waitFor(label: String) { rule.waitForIdle(); rule.waitUntil(25_000) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() } }
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        click("Produkty i preferencje")
        val accept = "Zapamiętaj jako domyślne"
        waitFor(accept)
        capture("produkty-preferencje-compose")
        click(accept)
        rule.onNodeWithText("Anuluj").performClick()
        assertEquals(null, app.choiceMemory.lookup("masło"))
        click(accept)
        rule.onNodeWithText("Tak, ustaw jako domyślny").performClick()
        waitFor("Moje domyślne (1)")
        rule.onNodeWithText("→ Masło extra").assertExists()
        assertEquals("U123", app.choiceMemory.lookup("masło")?.productRef)
        click("Usuń")
        waitFor(accept)
        assertEquals(null, app.choiceMemory.lookup("masło"))
        assertEquals(null, app.productSearch.enabled.value)
        click("Wyłącz wyszukiwanie online")
        assertEquals(false, app.productSearch.enabled.value)
        click("Zezwalaj na wyszukiwanie online")
        assertEquals(true, app.productSearch.enabled.value)
        click("Dziennik poprawek")
        click("Usuń dziennik")
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText("Usuń dziennik") and hasAnyAncestor(isDialog())).fetchSemanticsNodes().size == 1
        }
        rule.onNode(hasText("Usuń dziennik") and hasAnyAncestor(isDialog())).performClick()
        waitFor("Dziennik usunięty.")
        rule.waitForIdle()
        rule.onNodeWithTag("settings_content").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) {
            it(0f, -10_000f)
        }
        rule.waitForIdle()
        waitFor("Propozycja pojawi się po co najmniej dwóch poprawkach tej samej frazy na ten sam produkt.")
        rule.onNodeWithText(accept).assertDoesNotExist()
        click("Mikroelementy w Diecie")
        val micro = com.bioos.domain.micro.Micro.IRON
        click(micro.label)
        assertEquals(true, app.microHighlight.get(requireNotNull(profile.sex))?.contains(micro))
        rule.onNode(hasText("Przywróć domyślne", substring = true) and hasClickAction()).performScrollTo().performClick()
        assertEquals(null, app.microHighlight.get(requireNotNull(profile.sex)))
    }

    @Test fun interfejsPokazujeWersjeILicencjeOrazPozwalaWrocicZKlasycznegoWygladu() {
        val app = rule.activity.application as BioOsApp
        val profile = validProfile()
        runBlocking(Dispatchers.IO) { app.profileRepository.save(profile) }
        app.newUi.set(true)
        val original = app.configRepository.config.value
        val info = com.bioos.ui.about.BuildInfo.current()
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        fun click(label: String) = rule.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithContentDescription("Profil i ustawienia").performClick()
        click("Interfejs i aplikacja")
        rule.onNodeWithText(info.versionName).assertExists()
        rule.onNodeWithText("Schemat bazy: v${info.dbVersion}").assertExists()
        capture("interfejs-aplikacja-compose")
        click("Kopiuj dane wersji")
        rule.runOnIdle {
            val clip = app.getSystemService(android.content.ClipboardManager::class.java).primaryClip
            assertEquals(info.oneLine(), clip?.getItemAt(0)?.text?.toString())
        }
        click("Źródła i licencje")
        click("Krój pisma Inter")
        rule.waitForIdle()
        rule.waitUntil(25_000) {
            rule.onAllNodesWithText("SIL OPEN FONT LICENSE", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Zamknij").performClick()
        click("Źródła i licencje")
        rule.onNodeWithText("Resetuj historię trenera (zacznij od nowa)").assertExists()
        click("Resetuj historię trenera")
        rule.onNodeWithText("Zresetować historię trenera?").assertExists()
        rule.onNodeWithText("Anuluj").performClick()
        assertEquals(original, app.configRepository.config.value)
        assertEquals(profile, (app.profileRepository.state.value as ProfileState.Ready).profile)
        // B3: potwierdzenie resetu usuwa sesje i blok treningowy, ale zachowuje profil oraz historię celów dnia (daily_goal_snapshot, day_status)
        val dao = app.database.bioDao()
        runBlocking(Dispatchers.IO) {
            dao.insertSession(com.bioos.data.db.WorkoutSessionEntity(type = com.bioos.data.db.SessionType.STRENGTH, startedAtMs = 1000L, endedAtMs = 2000L))
            dao.putGoalSnapshot(com.bioos.data.db.DailyGoalSnapshotEntity("2026-12-08", 2200, 160, 70, 230, "FORMULA", "MAINTAIN", "AUTO", 1000L))
            dao.putDayStatus(com.bioos.data.db.DayStatusEntity("2026-12-08", weightLogged = true, entriesComplete = true, loggedKcal = 2100, updatedAtMs = 1000L))
            // Odróżnij bezpieczną odmowę utworzenia migawki od pominięcia operacji na sesjach.
            val result = app.resetTrainerHistory(clearInjuries = false)
            org.junit.Assert.assertTrue("$result Długość ścieżki bazy: ${app.database.openHelper.readableDatabase.path?.length}",
                result.startsWith("Zresetowano historię trenera."))
            org.junit.Assert.assertTrue(com.bioos.data.db.DatabaseRestore.hasUndo(app))
            assertEquals(0, dao.getRecentSessions(10).size)
            assertEquals(2200, dao.goalSnapshot("2026-12-08")?.targetKcal)
            assertEquals(true, dao.dayStatus("2026-12-08")?.entriesComplete)
        }
    }

    private fun capture(name: String = "ustawienia-compose") {
        if (TestLab.current.option("BIOOS_SETTINGS_RENDER") != "1") return
        rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File(TestLab.current.reports("ui"), "$name.png")
            file.parentFile?.mkdirs()
            file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
