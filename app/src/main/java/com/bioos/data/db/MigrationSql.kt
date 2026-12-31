package com.bioos.data.db

import com.bioos.domain.strength.ExerciseCatalog

/**
 * SQL migracji w czystym Kotlinie (bez Androida), żeby dało się je przetestować na JVM
 * (sqlite-jdbc) na schemacie z `app/schemas/.../7.json` i `8.json`.
 */
object MigrationSql {
    val strengthContext = mapOf(
        "setRole" to "TEXT", "loadIdentity" to "TEXT", "planRevision" to "INTEGER",
        "techniqueIssue" to "INTEGER", "stopped" to "INTEGER", "hrrSampleAtMs" to "INTEGER"
    )
    val V39_TO_V40 = strengthContext.map { (name, type) ->
        "ALTER TABLE strength_sets ADD COLUMN `$name` $type"
    } + "CREATE TABLE strength_preferences (movement TEXT NOT NULL PRIMARY KEY, payload TEXT NOT NULL, revision INTEGER NOT NULL)"

    val V38_TO_V39 = listOf(
        "CREATE TABLE IF NOT EXISTS photo_receipts (draftId TEXT NOT NULL, itemId INTEGER NOT NULL, logId INTEGER NOT NULL, PRIMARY KEY(draftId, itemId))",
        "CREATE TABLE IF NOT EXISTS pending_trainer_reset (id INTEGER NOT NULL, operation TEXT NOT NULL, zoneMin INTEGER, zoneMax INTEGER, PRIMARY KEY(id))"
    )
    val exactDishColumns = listOf("exact_kcal", "exact_proteinG", "exact_fatG", "exact_carbsG")


    /**
     * 7 → 8:
     *  - usunięcie sesji SLEEP wraz z danymi zależnymi (moduł SleepLab został usunięty),
     *  - przebudowa `telemetry_points` bez kolumn audioDbfs / audioEventType / cameraMotionPercent
     *    (SQLite na Androidzie 10 nie ma DROP COLUMN).
     * Definicja tabeli musi być identyczna z tą, którą Room zapisuje w schemacie 8.json.
     */
    val V7_TO_V8: List<String> = listOf(
        "DELETE FROM telemetry_points WHERE sessionId IN (SELECT id FROM workout_sessions WHERE type = 'SLEEP')",
        "DELETE FROM strength_sets WHERE sessionId IN (SELECT id FROM workout_sessions WHERE type = 'SLEEP')",
        "DELETE FROM workout_sessions WHERE type = 'SLEEP'",
        "CREATE TABLE IF NOT EXISTS `telemetry_points_new` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`sessionId` INTEGER NOT NULL, " +
            "`timestampMs` INTEGER NOT NULL, " +
            "`bpm` INTEGER, " +
            "`rmssdMs` REAL, " +
            "`hrStatus` TEXT NOT NULL, " +
            "`latitude` REAL, " +
            "`longitude` REAL, " +
            "`speedMps` REAL, " +
            "FOREIGN KEY(`sessionId`) REFERENCES `workout_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "INSERT INTO telemetry_points_new (id, sessionId, timestampMs, bpm, rmssdMs, hrStatus, latitude, longitude, speedMps) " +
            "SELECT id, sessionId, timestampMs, bpm, rmssdMs, hrStatus, latitude, longitude, speedMps FROM telemetry_points",
        "DROP TABLE telemetry_points",
        "ALTER TABLE telemetry_points_new RENAME TO telemetry_points",
        "CREATE INDEX IF NOT EXISTS `index_telemetry_points_sessionId` ON `telemetry_points` (`sessionId`)",
        "CREATE INDEX IF NOT EXISTS `index_telemetry_points_timestampMs` ON `telemetry_points` (`timestampMs`)"
    )

    /**
     * 8 → 9: tabele profilu użytkownika i wykluczeń żywieniowych (wyłącznie nowe tabele —
     * istniejące dane nie są dotykane). Definicje identyczne z `9.json`.
     */
    val V8_TO_V9: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `user_profile` (" +
            "`id` INTEGER NOT NULL, " +
            "`ageYears` INTEGER NOT NULL, " +
            "`heightCm` INTEGER NOT NULL, " +
            "`weightKg` REAL NOT NULL, " +
            "`targetWeightKg` REAL, " +
            "`goal` TEXT NOT NULL, " +
            "`paceKgPerWeek` REAL NOT NULL, " +
            "`experience` TEXT NOT NULL, " +
            "`trainingDays` INTEGER NOT NULL, " +
            "`equipment` TEXT NOT NULL, " +
            "`injuries` TEXT NOT NULL, " +
            "`diet` TEXT NOT NULL, " +
            "`lactoseFree` INTEGER NOT NULL, " +
            "`maxCookMinutes` INTEGER NOT NULL, " +
            "`hrMaxBpm` INTEGER, " +
            "`disclaimerAcceptedAtMs` INTEGER NOT NULL, " +
            "`createdAtMs` INTEGER NOT NULL, " +
            "`updatedAtMs` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `food_exclusions` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`kind` TEXT NOT NULL, " +
            "`term` TEXT NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_food_exclusions_kind_term` ON `food_exclusions` (`kind`, `term`)"
    )

    /**
     * 9 → 10: priorytety treningu w profilu + cel żywieniowy bez „wydolności”.
     *  - dodaje kolumny priorityStrength / priorityZone2 / priorityIntervals (0–3),
     *  - istniejący profil NIE jest kasowany: priorytety wyprowadzamy ze starego celu
     *    (masa → siła 3, strefa 2 = 1, interwały 0; redukcja → 2/2/1; wydolność → 1/3/2),
     *  - stary cel ENDURANCE staje się MAINTAIN (kalorie i tak liczyły się jak utrzymanie).
     * Użytkownik widzi te wartości w Profilu i może je zmienić.
     */
    val V9_TO_V10: List<String> = listOf(
        "ALTER TABLE `user_profile` ADD COLUMN `priorityStrength` INTEGER NOT NULL DEFAULT 2",
        "ALTER TABLE `user_profile` ADD COLUMN `priorityZone2` INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE `user_profile` ADD COLUMN `priorityIntervals` INTEGER NOT NULL DEFAULT 1",
        "UPDATE `user_profile` SET `priorityStrength` = 3, `priorityZone2` = 1, `priorityIntervals` = 0 WHERE `goal` = 'MASS'",
        "UPDATE `user_profile` SET `priorityStrength` = 2, `priorityZone2` = 2, `priorityIntervals` = 1 WHERE `goal` = 'CUT'",
        "UPDATE `user_profile` SET `priorityStrength` = 1, `priorityZone2` = 3, `priorityIntervals` = 2 WHERE `goal` = 'ENDURANCE'",
        "UPDATE `user_profile` SET `goal` = 'MAINTAIN' WHERE `goal` = 'ENDURANCE'"
    )

    /**
     * 10 → 11 (adaptacyjne TDEE): tabela dziennej wagi `weight_log` i stan celu kcal `calorie_target_state`.
     * Istniejące dane nie są ruszane. Seria wagi jest uzupełniana kopią wag z `body_metrics` (ostatni wpis z dnia wygrywa;
     * dzień liczony w czasie lokalnym telefonu, tak samo jak `nutrition_logs.dayKey`).
     */
    val V10_TO_V11: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `weight_log` (" +
            "`dayKey` TEXT NOT NULL, " +
            "`weightKg` REAL NOT NULL, " +
            "`timestampMs` INTEGER NOT NULL, " +
            "PRIMARY KEY(`dayKey`))",
        "CREATE TABLE IF NOT EXISTS `calorie_target_state` (" +
            "`id` INTEGER NOT NULL, " +
            "`targetKcal` INTEGER NOT NULL, " +
            "`changedOnDayKey` TEXT NOT NULL, " +
            "`goal` TEXT NOT NULL, " +
            "`previousKcal` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`))",
        "INSERT OR REPLACE INTO `weight_log` (`dayKey`, `weightKg`, `timestampMs`) " +
            "SELECT strftime('%Y-%m-%d', `timestampMs` / 1000, 'unixepoch', 'localtime'), `weightKg`, `timestampMs` " +
            "FROM `body_metrics` ORDER BY `timestampMs` ASC"
    )

    /**
     * 16 → 17 (oznaczanie szacunków AI): wpisy posiłków i własne dania dostają `estimateSource` (AI/OFFLINE/USER/UNKNOWN) i
     * `estimateConfirmed`. Istniejące wiersze: UNKNOWN + potwierdzone (nie wiemy, skąd były liczby), z wyjątkiem wpisów offline
     * czekających na AI (`needsAiSync = 1`) — te są szacunkiem z katalogu offline, niepotwierdzonym. Definicje zgodne z `17.json`.
     */
    val V16_TO_V17: List<String> = listOf(
        "ALTER TABLE `nutrition_logs` ADD COLUMN `estimateSource` TEXT NOT NULL DEFAULT 'UNKNOWN'",
        "ALTER TABLE `nutrition_logs` ADD COLUMN `estimateConfirmed` INTEGER NOT NULL DEFAULT 1",
        "ALTER TABLE `saved_dishes` ADD COLUMN `estimateSource` TEXT NOT NULL DEFAULT 'UNKNOWN'",
        "ALTER TABLE `saved_dishes` ADD COLUMN `estimateConfirmed` INTEGER NOT NULL DEFAULT 1",
        "UPDATE `nutrition_logs` SET `estimateSource` = 'OFFLINE', `estimateConfirmed` = 0 WHERE `needsAiSync` = 1"
    )

    /**
     * 15 → 16 (H9 / HRV, ekran Dziś): wyłącznie nowe tabele — sesje pomiaru HRV z surowymi R-R (`hrv_session`) i poranny zapis dnia
     * (`morning_readiness`: HRV, tętno spoczynkowe, sen, gotowość). Istniejące dane nie są ruszane. Definicje identyczne z `16.json`.
     */
    val V15_TO_V16: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `hrv_session` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayKey` TEXT NOT NULL, `startedAtMs` INTEGER NOT NULL, " +
            "`durationSec` INTEGER NOT NULL, `beatCount` INTEGER NOT NULL, `validBeatCount` INTEGER NOT NULL, " +
            "`artifactFraction` REAL NOT NULL, `rmssdMs` REAL, `restingBpm` INTEGER, `accepted` INTEGER NOT NULL, `rrRaw` TEXT NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_hrv_session_dayKey` ON `hrv_session` (`dayKey`)",
        "CREATE TABLE IF NOT EXISTS `morning_readiness` (" +
            "`dayKey` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, `rmssdMs` REAL, `restingBpm` INTEGER, " +
            "`hrvSessionId` INTEGER, `sleepHours` REAL, `readiness` INTEGER, PRIMARY KEY(`dayKey`))"
    )

    /**
     * 14 → 15 (Tygodniowa Korekta): wyłącznie nowe tabele — raporty check-in (jeden na tydzień) i dodatkowe serie z zaakceptowanych
     * korekt. Istniejące dane nie są ruszane. Definicje identyczne z `15.json`.
     */
    val V14_TO_V15: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `checkin_report` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dayKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
            "`goal` TEXT NOT NULL, `verdictKind` TEXT NOT NULL, `verdict` TEXT NOT NULL, `reportJson` TEXT NOT NULL, " +
            "`decisionsJson` TEXT NOT NULL, `sleepHours` REAL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_checkin_report_weekKey` ON `checkin_report` (`weekKey`)",
        "CREATE TABLE IF NOT EXISTS `volume_adjustment` (" +
            "`groupName` TEXT NOT NULL, `extraSets` INTEGER NOT NULL, `moveFirst` INTEGER NOT NULL, `sinceDayKey` TEXT NOT NULL, PRIMARY KEY(`groupName`))"
    )

    /**
     * 13 → 14 (pełne pomiary ciała): `body_measurements` (2 odczyty na miejsce) i `body_photos`. Wiersze starej `body_metrics`
     * są KOPIOWANE (talia/klatka/biceps → odczyt A, odczyt B pusty; poranne tętno i HRV zachowane); ostatni wpis z dnia wygrywa.
     * `body_metrics` zostaje w bazie jako archiwum (bez usuwania danych). Waga z tej tabeli trafiła do `weight_log` w migracji 10→11.
     */
    val V13_TO_V14: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `body_measurements` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayKey` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, " +
            "`waistA` REAL, `waistB` REAL, `chestA` REAL, `chestB` REAL, `bicepsA` REAL, `bicepsB` REAL, " +
            "`forearmA` REAL, `forearmB` REAL, `thighA` REAL, `thighB` REAL, `calfA` REAL, `calfB` REAL, " +
            "`hipsA` REAL, `hipsB` REAL, `neckA` REAL, `neckB` REAL, `shouldersA` REAL, `shouldersB` REAL, " +
            "`morningRestingBpm` INTEGER, `morningRmssdMs` REAL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_body_measurements_dayKey` ON `body_measurements` (`dayKey`)",
        "CREATE TABLE IF NOT EXISTS `body_photos` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayKey` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, " +
            "`angle` TEXT NOT NULL, `fileName` TEXT NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_body_photos_dayKey` ON `body_photos` (`dayKey`)",
        "INSERT OR REPLACE INTO `body_measurements` (`dayKey`, `timestampMs`, `waistA`, `chestA`, `bicepsA`, `morningRestingBpm`, `morningRmssdMs`) " +
            "SELECT strftime('%Y-%m-%d', `timestampMs` / 1000, 'unixepoch', 'localtime'), `timestampMs`, `waistCm`, `chestCm`, `bicepsCm`, " +
            "`morningRestingBpm`, `morningRmssdMs` FROM `body_metrics` ORDER BY `timestampMs` ASC"
    )

    /**
     * 12 → 13 (plan siłowy): wyłącznie nowe tabele — plan, dni, pozycje i blok treningowy. Istniejące dane nie są ruszane;
     * plan powstaje dopiero po kliknięciu „Wygeneruj plan”. Definicje identyczne z `13.json`.
     */
    val V12_TO_V13: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `training_plan` (" +
            "`id` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL, `splitType` TEXT NOT NULL, " +
            "`nextDayIndex` INTEGER NOT NULL, `signature` TEXT NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `plan_day` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `planId` INTEGER NOT NULL, `dayIndex` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
            "FOREIGN KEY(`planId`) REFERENCES `training_plan`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_plan_day_planId` ON `plan_day` (`planId`)",
        "CREATE TABLE IF NOT EXISTS `plan_item` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
            "`exerciseId` TEXT NOT NULL, `groupName` TEXT NOT NULL, " +
            "FOREIGN KEY(`dayId`) REFERENCES `plan_day`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_plan_item_dayId` ON `plan_item` (`dayId`)",
        "CREATE TABLE IF NOT EXISTS `training_block` (" +
            "`id` INTEGER NOT NULL, `startDayKey` TEXT NOT NULL, `accumulationWeeks` INTEGER NOT NULL, `deloadStartDayKey` TEXT, PRIMARY KEY(`id`))"
    )

    /**
     * 11 → 12 (katalog ćwiczeń): kolumna `strength_sets.exerciseId` + indeks. Istniejące serie dostają ID tam, gdzie nazwa
     * pasuje DOKŁADNIE (bez rozróżniania wielkości ASCII) do nazwy lub dawnego aliasu z katalogu; reszta zostaje NULL =
     * ćwiczenie własne. Żadnych podciągów i zgadywania. `exerciseName` zostaje bez zmian.
     */
    fun v11ToV12(): List<String> = buildList {
        add("ALTER TABLE `strength_sets` ADD COLUMN `exerciseId` TEXT")
        add("CREATE INDEX IF NOT EXISTS `index_strength_sets_exerciseId` ON `strength_sets` (`exerciseId`)")
        for ((name, id) in ExerciseCatalog.legacyNameToId()) {
            val safeName = name.replace("'", "''")
            add("UPDATE `strength_sets` SET `exerciseId` = '$id' WHERE `exerciseId` IS NULL AND `exerciseName` = '$safeName' COLLATE NOCASE")
        }
    }

    /** 17 → 18 (baza produktów): wyłącznie nowa tabela `products`. Definicja identyczna z `18.json`. */
    val V17_TO_V18: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `products` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `brand` TEXT, `barcode` TEXT, " +
            "`aliases` TEXT NOT NULL DEFAULT '', `kcal100` REAL NOT NULL, `protein100` REAL NOT NULL, `fat100` REAL NOT NULL, " +
            "`carbs100` REAL NOT NULL, `fiber100` REAL, `sodiumMg100` REAL, `potassiumMg100` REAL, `magnesiumMg100` REAL, " +
            "`zincMg100` REAL, `seleniumMcg100` REAL, `vitaminDIu100` REAL, `omega3Mg100` REAL, `source` TEXT NOT NULL, " +
            "`confirmed` INTEGER NOT NULL DEFAULT 1, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_products_barcode` ON `products` (`barcode`)"
    )

    /**
     * 18 → 19 (silnik dań): wyłącznie dodane kolumny — `saved_dishes` (składniki JSON, waga gotowego dania, porcje, sód/wit. D/omega-3, flaga
     * niekompletnego mikro) i `nutrition_logs` (typ posiłku, flaga niekompletnego mikro). Istniejące dania i wpisy zostają bez zmian
     * (nowe kolumny: NULL albo 0). Definicje identyczne z `19.json`.
     */
    val V18_TO_V19: List<String> = listOf(
        "ALTER TABLE `saved_dishes` ADD COLUMN `ingredientsJson` TEXT",
        "ALTER TABLE `saved_dishes` ADD COLUMN `cookedWeightGrams` INTEGER",
        "ALTER TABLE `saved_dishes` ADD COLUMN `portions` INTEGER",
        "ALTER TABLE `saved_dishes` ADD COLUMN `totalSodiumMg` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `saved_dishes` ADD COLUMN `totalVitaminDIu` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `saved_dishes` ADD COLUMN `totalOmega3Mg` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `saved_dishes` ADD COLUMN `microIncomplete` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `nutrition_logs` ADD COLUMN `mealType` TEXT",
        "ALTER TABLE `nutrition_logs` ADD COLUMN `microIncomplete` INTEGER NOT NULL DEFAULT 0"
    )

    /** 19 → 20 (Kuchnia Live): kolumna `products.pieceWeightG` + nowe tabele rozmów. Definicje identyczne z `20.json`. Istniejące dane nietknięte. */
    val V19_TO_V20: List<String> = listOf(
        "ALTER TABLE `products` ADD COLUMN `pieceWeightG` REAL",
        "CREATE TABLE IF NOT EXISTS `kitchen_conversation` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, `status` TEXT NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_kitchen_conversation_updatedAtMs` ON `kitchen_conversation` (`updatedAtMs`)",
        "CREATE TABLE IF NOT EXISTS `kitchen_message` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `conversationId` INTEGER NOT NULL, `role` TEXT NOT NULL, `text` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, `detailsJson` TEXT, FOREIGN KEY(`conversationId`) REFERENCES `kitchen_conversation`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_kitchen_message_conversationId` ON `kitchen_message` (`conversationId`)",
        "CREATE TABLE IF NOT EXISTS `kitchen_summary` (`conversationId` INTEGER NOT NULL, `text` TEXT NOT NULL, `coversUpToMessageId` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`conversationId`), FOREIGN KEY(`conversationId`) REFERENCES `kitchen_conversation`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `kitchen_draft` (`conversationId` INTEGER NOT NULL, `name` TEXT NOT NULL, `ingredientsJson` TEXT NOT NULL, `cookedWeightG` REAL, `portions` INTEGER, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`conversationId`), FOREIGN KEY(`conversationId`) REFERENCES `kitchen_conversation`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"

    )

    /**
     * 20 → 21 (płeć w profilu): `sex` i `smallStepsOverride` bez wartości (NULL = nie wybrano — NIE ustawiamy płci domyślnie),
     * `safetyAck` = 0 (istniejący profil musi zaznaczyć „Rozumiem”). Definicje identyczne z `21.json`.
     */
    val V20_TO_V21: List<String> = listOf(
        "ALTER TABLE `user_profile` ADD COLUMN `sex` TEXT",
        "ALTER TABLE `user_profile` ADD COLUMN `smallStepsOverride` INTEGER",
        "ALTER TABLE `user_profile` ADD COLUMN `safetyAck` INTEGER NOT NULL DEFAULT 0"
    )

    /** 21 → 22 (dziennik cyklu): nowa tabela `cycle_period`; istniejące dane nietknięte. Definicja identyczna z `22.json`. */
    /** 28 → 29: powiązanie rozmowa–przepis, kroki w szkicu rozmowy, ostatnie otwarcie przepisu. Definicje identyczne z `29.json`. */
    val V28_TO_V29: List<String> = listOf(
        "ALTER TABLE `kitchen_conversation` ADD COLUMN `recipeId` INTEGER",
        "ALTER TABLE `kitchen_draft` ADD COLUMN `steps` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `lastOpenedAtMs` INTEGER"
    )

    /** 27 → 28: przepisy = dania z opcjonalnymi krokami, czasem, notatkami, tagami, pochodzeniem, ulubionymi i „ostatnio użyte” (ta sama tabela `saved_dishes`). Definicje identyczne z `28.json`. */
    val V27_TO_V28: List<String> = listOf(
        "ALTER TABLE `saved_dishes` ADD COLUMN `steps` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `prepMinutes` INTEGER",
        "ALTER TABLE `saved_dishes` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `origin` TEXT NOT NULL DEFAULT 'MANUAL'",
        "ALTER TABLE `saved_dishes` ADD COLUMN `favorite` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `saved_dishes` ADD COLUMN `lastUsedAtMs` INTEGER"
    )

    /** 26 → 27: usunięto opcję „nie podaję” z płci — takie profile wracają do „nie wybrano” (NULL) i aplikacja wymusza wybór. Schemat bez zmian (identyczny z `27.json`). */
    val V26_TO_V27: List<String> = listOf(
        "UPDATE `user_profile` SET `sex` = NULL WHERE `sex` = 'UNDISCLOSED'"
    )

    /** 25 → 26: sumy 7 dodatkowych mikro w dzienniku i daniach (wartości, lista „brak danych”, lista szacunków AI). Stare wpisy: dodatkowe 7 = brak danych. */
    val V25_TO_V26: List<String> = listOf(
        "ALTER TABLE `nutrition_logs` ADD COLUMN `microExtra` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `nutrition_logs` ADD COLUMN `microMissing` TEXT NOT NULL DEFAULT 'zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany'",
        "ALTER TABLE `nutrition_logs` ADD COLUMN `microAi` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `microExtra` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `saved_dishes` ADD COLUMN `microMissing` TEXT NOT NULL DEFAULT 'zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany'",
        "ALTER TABLE `saved_dishes` ADD COLUMN `microAi` TEXT NOT NULL DEFAULT ''"
    )

    /** 24 → 25: pochodzenie mikroelementów produktu (`product_micro`) i cache prób uzupełniania (`micro_fill_log`). Definicje identyczne z `25.json`. */
    val V24_TO_V25: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `product_micro` (`productId` INTEGER NOT NULL, `nutrient` TEXT NOT NULL, `value` REAL, `source` TEXT NOT NULL, `confidence` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`productId`, `nutrient`), FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_product_micro_productId` ON `product_micro` (`productId`)",
        "CREATE TABLE IF NOT EXISTS `micro_fill_log` (`productKey` TEXT NOT NULL, `attemptedAtMs` INTEGER NOT NULL, `aiAsked` INTEGER NOT NULL, PRIMARY KEY(`productKey`))"
    )

    /** 22 → 23: `products.pieceWeightDefault` (waga sztuki domyślna z USDA). Definicja identyczna z `23.json`. */
    /** 23 → 24: `products.pieceWeightAi` (waga sztuki z szacunku AI). Definicja identyczna z `24.json`. */
    /** 30 → 31: produkty liczone w porcjach (suplementy). Definicja identyczna z `31.json`. */
    val V30_TO_V31: List<String> = listOf(
        "ALTER TABLE `products` ADD COLUMN `portionBased` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `products` ADD COLUMN `portionLabel` TEXT"
    )

    val V29_TO_V30: List<String> = listOf(
        "ALTER TABLE `products` ADD COLUMN `cupG` REAL",
        "ALTER TABLE `products` ADD COLUMN `tbspG` REAL",
        "ALTER TABLE `products` ADD COLUMN `tspG` REAL",
        "ALTER TABLE `products` ADD COLUMN `densityGPerMl` REAL"
    )

    val V23_TO_V24: List<String> = listOf(
        "ALTER TABLE `products` ADD COLUMN `pieceWeightAi` INTEGER NOT NULL DEFAULT 0"
    )

    val V22_TO_V23: List<String> = listOf(
        "ALTER TABLE `products` ADD COLUMN `pieceWeightDefault` INTEGER NOT NULL DEFAULT 0"
    )

    val V21_TO_V22: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `cycle_period` (`startDayKey` TEXT NOT NULL, `endDayKey` TEXT, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`startDayKey`))"
    )

    /**
     * 31 → 32: przepisy osobno od dań. Nowa tabela `recipes` + `saved_dishes.sourceRecipeId`. Dania Z KROKAMI (oraz dania, z którymi powiązano rozmowy w Kuchni) są KOPIOWANE do przepisów
     * (nic nie jest usuwane ani zmieniane w daniach poza nową kolumną), dania dostają `sourceRecipeId`, a rozmowy powiązane z przepisem wskazują na kopię (`recipes.id`). Definicja tabeli identyczna z `32.json`.
     */
    /**
     * 32→33: pełny USDA SR Legacy jako tabela referencyjna `usda_food` (kategoria, flaga ukrycia `hidden`, opis, oryginalny wiersz assetu). Tylko CREATE: nic w istniejących tabelach się nie zmienia;
     * zawartość wypełnia import w tle przy pierwszym uruchomieniu ([com.bioos.data.products.UsdaCatalogImporter]).
     */
    /**
     * 33→34: historia celów i kroków (zbieranie danych pod zakładkę Historia, wstecz nie do odtworzenia): `daily_goal_snapshot` (cel kcal/makro dnia),
     * `step_history` (kroki dnia, cel, flaga „~”), `goal_result` (wynik celu dnia: w celu / z uwagą / wpadka / brak danych). Tylko CREATE — istniejące tabele i dane nietknięte.
     * Kopia JSON bazy przed migracją: automatycznie ([DbBackup.exportIfNeeded]). Definicje identyczne z `34.json`.
     */
    /**
     * 34→35: `nutrition_logs.ingredientsJson` (składniki zjedzonej porcji — edycja gramatury i ponowny wybór produktu; NULL dla wpisów sprzed v35 i ręcznych) oraz `day_status`
     * (dzienne flagi „waga zapisana” i „zapisy kompletne” pod serie; bez UI). ALTER ADD COLUMN bez zmiany istniejących danych; kopia JSON bazy przed migracją: automatycznie ([DbBackup.exportIfNeeded]). Definicje identyczne z `35.json`.
     */
    /**
     * 35→36: lokalny dziennik poprawek (`correction_event`) i licznik zatwierdzeń bez zmian (`correction_counter`). Tylko CREATE — istniejące dane nietknięte; kopia JSON bazy przed migracją: automatycznie
     * ([DbBackup.exportIfNeeded]). Definicje identyczne z `36.json`.
     */
    /**
     * 36→37: `kitchen_draft.optionsJson` — opcje pozycji „do wyboru” (id produktów i etykiety) zapisane razem ze szkicem, żeby przeżyły restart aplikacji.
     * ALTER ADD COLUMN z wartością domyślną, istniejące dane nietknięte; kopia JSON bazy przed migracją: automatycznie ([DbBackup.exportIfNeeded]). Definicja identyczna z `37.json`.
     */
    val V37_TO_V38: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `incomplete_intake` (`dayKey` TEXT NOT NULL, `markedAtMs` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))"
    )

    val V36_TO_V37: List<String> = listOf(
        "ALTER TABLE `kitchen_draft` ADD COLUMN `optionsJson` TEXT NOT NULL DEFAULT ''"
    )

    val V35_TO_V36: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `correction_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMs` INTEGER NOT NULL, `context` TEXT NOT NULL, `phraseKey` TEXT NOT NULL, `phrase` TEXT NOT NULL, `originalProductId` INTEGER, `originalSource` TEXT, `originalStatus` TEXT NOT NULL, `chosenKind` TEXT NOT NULL, `chosenProductId` INTEGER, `chosenSource` TEXT, `chosenRef` TEXT, `chosenName` TEXT, `risk` TEXT NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `correction_counter` (`dayKey` TEXT NOT NULL, `confirmedUnchanged` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))"
    )

    val V34_TO_V35: List<String> = listOf(
        "ALTER TABLE `nutrition_logs` ADD COLUMN `ingredientsJson` TEXT",
        "CREATE TABLE IF NOT EXISTS `day_status` (`dayKey` TEXT NOT NULL, `weightLogged` INTEGER NOT NULL, `entriesComplete` INTEGER NOT NULL, `loggedKcal` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))"
    )

    val V33_TO_V34: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `daily_goal_snapshot` (`dayKey` TEXT NOT NULL, `targetKcal` INTEGER NOT NULL, `proteinG` INTEGER NOT NULL, `fatG` INTEGER NOT NULL, `carbsG` INTEGER NOT NULL, `mode` TEXT NOT NULL, `goal` TEXT NOT NULL, `source` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))",
        "CREATE TABLE IF NOT EXISTS `step_history` (`dayKey` TEXT NOT NULL, `steps` INTEGER NOT NULL, `goal` INTEGER, `approximate` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))",
        "CREATE TABLE IF NOT EXISTS `goal_result` (`dayKey` TEXT NOT NULL, `goalType` TEXT NOT NULL, `target` REAL, `actual` REAL, `percent` INTEGER, `status` TEXT NOT NULL, `note` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`dayKey`, `goalType`))"
    )

    val V32_TO_V33: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `usda_food` (`fdcId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, `category` TEXT NOT NULL, `hidden` INTEGER NOT NULL, `description` TEXT NOT NULL, `row` TEXT NOT NULL, PRIMARY KEY(`fdcId`))",
        "CREATE INDEX IF NOT EXISTS `index_usda_food_hidden` ON `usda_food` (`hidden`)"
    )

    val V31_TO_V32: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `recipes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `ingredientsJson` TEXT NOT NULL DEFAULT '[]', `steps` TEXT NOT NULL DEFAULT '', " +
            "`prepMinutes` INTEGER, `tempC` INTEGER, `portions` INTEGER, `pieces` INTEGER, `sourceUrl` TEXT, `notes` TEXT NOT NULL DEFAULT '', `tags` TEXT NOT NULL DEFAULT '', " +
            "`origin` TEXT NOT NULL DEFAULT 'MANUAL', `favorite` INTEGER NOT NULL DEFAULT 0, `lastUsedAtMs` INTEGER, `lastOpenedAtMs` INTEGER, `status` TEXT NOT NULL DEFAULT 'READY', " +
            "`createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, `legacyDishId` INTEGER)",
        "CREATE INDEX IF NOT EXISTS `index_recipes_updatedAtMs` ON `recipes` (`updatedAtMs`)",
        "ALTER TABLE `saved_dishes` ADD COLUMN `sourceRecipeId` INTEGER",
        "INSERT INTO `recipes` (`name`, `ingredientsJson`, `steps`, `prepMinutes`, `portions`, `notes`, `tags`, `origin`, `favorite`, `lastUsedAtMs`, `lastOpenedAtMs`, `status`, `createdAtMs`, `updatedAtMs`, `legacyDishId`) " +
            "SELECT `dishName`, COALESCE(`ingredientsJson`, '[]'), `steps`, `prepMinutes`, `portions`, `notes`, `tags`, `origin`, `favorite`, `lastUsedAtMs`, `lastOpenedAtMs`, 'READY', " +
            "CAST(strftime('%s','now') AS INTEGER) * 1000, CAST(strftime('%s','now') AS INTEGER) * 1000, `id` FROM `saved_dishes` " +
            "WHERE `steps` <> '' OR `id` IN (SELECT `recipeId` FROM `kitchen_conversation` WHERE `recipeId` IS NOT NULL)",
        "UPDATE `saved_dishes` SET `sourceRecipeId` = (SELECT r.`id` FROM `recipes` r WHERE r.`legacyDishId` = `saved_dishes`.`id`) WHERE `id` IN (SELECT `legacyDishId` FROM `recipes` WHERE `legacyDishId` IS NOT NULL)",
        "UPDATE `kitchen_conversation` SET `recipeId` = (SELECT r.`id` FROM `recipes` r WHERE r.`legacyDishId` = `kitchen_conversation`.`recipeId`) WHERE `recipeId` IS NOT NULL"
    )
}
