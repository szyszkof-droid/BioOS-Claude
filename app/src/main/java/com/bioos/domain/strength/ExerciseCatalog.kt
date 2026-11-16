package com.bioos.domain.strength

import com.bioos.domain.strength.EquipmentTier.DUMBBELLS
import com.bioos.domain.strength.EquipmentTier.GYM
import com.bioos.domain.strength.EquipmentTier.HOME
import com.bioos.domain.strength.ExerciseType.COMPOUND
import com.bioos.domain.strength.ExerciseType.ISOLATION
import com.bioos.domain.strength.Joint.ELBOW
import com.bioos.domain.strength.Joint.KNEE
import com.bioos.domain.strength.Joint.LOWER_BACK
import com.bioos.domain.strength.Joint.SHOULDER
import com.bioos.domain.strength.MuscleGroup.ABS
import com.bioos.domain.strength.MuscleGroup.BACK
import com.bioos.domain.strength.MuscleGroup.BICEPS
import com.bioos.domain.strength.MuscleGroup.CALVES
import com.bioos.domain.strength.MuscleGroup.CHEST
import com.bioos.domain.strength.MuscleGroup.GLUTES
import com.bioos.domain.strength.MuscleGroup.HAMSTRINGS
import com.bioos.domain.strength.MuscleGroup.QUADS
import com.bioos.domain.strength.MuscleGroup.SHOULDERS
import com.bioos.domain.strength.MuscleGroup.TRICEPS

/**
 * Katalog ćwiczeń ze stałymi ID — jedno źródło prawdy dla planu, progresji, historii i Atlasu.
 * Kolejność = preferencja generatora (pierwsze pasujące ćwiczenie w grupie wygrywa).
 * Teksty techniki są neutralnymi wskazówkami wykonania (bez obietnic zdrowotnych).
 */
object ExerciseCatalog {

    private fun ex(
        id: String, name: String, group: MuscleGroup, type: ExerciseType, tier: EquipmentTier, startBw: Float,
        alt: List<String>, db: List<String>, muscles: String, steps: List<String>, cues: List<String>, video: String,
        joints: Set<Joint> = emptySet(), secondary: List<MuscleGroup> = emptyList(), aliases: List<String> = emptyList()
    ) = Exercise(
        id = id, namePl = name, group = group, type = type, tier = tier, startBodyweightFraction = startBw,
        jointStress = joints, secondaryGroups = secondary, aliases = aliases, alternatives = alt, freeDbNames = db,
        musclesText = muscles, steps = steps, cues = cues, videoQuery = video
    )

    val all: List<Exercise> = listOf(
        // ---------- KLATKA ----------
        ex("bench_bb", "Wyciskanie sztangi leżąc", CHEST, COMPOUND, GYM, 0.5f, listOf("bench_db", "incline_db"),
            listOf("Barbell Bench Press - Medium Grip"), "Mięsień piersiowy większy, przedni akton barków, triceps",
            listOf("1. Ściągnij łopatki w dół i do siebie, stopy oprzyj stabilnie o podłogę.", "2. Opuść sztangę na dolną część klatki, wyciśnij w górę z wydechem."),
            listOf("Łokcie pod kątem ok. 45–60° od tułowia.", "Łopatki ściągnięte przez całą serię.", "Kontrolowane opuszczanie, bez odbicia od klatki."),
            "Wyciskanie sztangi leżąc technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS, SHOULDERS), aliases = listOf("Wyciskanie sztangi leżąc")),
        ex("bench_db", "Wyciskanie hantli na ławce", CHEST, COMPOUND, DUMBBELLS, 0.22f, listOf("incline_db", "pushup"),
            listOf("Dumbbell Bench Press"), "Mięsień piersiowy większy, przedni akton barków, triceps",
            listOf("1. Połóż się na ławce, łopatki ściągnięte, hantle nad klatką.", "2. Opuść hantle z łokciami ok. 45° od ciała i wyciśnij z wydechem."),
            listOf("Nadgarstki w linii przedramion.", "Hantle prowadź po lekkim łuku nad klatkę.", "Nie zderzaj hantli na górze."),
            "Wyciskanie hantli na ławce płaskiej technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS, SHOULDERS), aliases = listOf("Wyciskanie hantli na ławce")),
        ex("incline_db", "Wyciskanie hantli skos dodatni", CHEST, COMPOUND, DUMBBELLS, 0.18f, listOf("bench_db", "pushup"),
            listOf("Incline Dumbbell Press"), "Górna część mięśnia piersiowego, przedni akton barków, triceps",
            listOf("1. Oparcie ławki ok. 30°, łopatki ściągnięte.", "2. Opuść hantle do poziomu klatki i wyciśnij z wydechem."),
            listOf("Kąt ławki ok. 30° — wyższy przenosi pracę na barki.", "Łokcie ok. 45° od tułowia.", "Pełny, kontrolowany zakres ruchu."),
            "Wyciskanie hantli na ławce skośnej technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS, SHOULDERS), aliases = listOf("Wyciskanie hantli skos dodatni")),
        ex("dips", "Pompki na poręczach (Dipy)", CHEST, COMPOUND, GYM, 0f, listOf("pushup", "bench_db"),
            listOf("Dips - Chest Version"), "Dolna część klatki piersiowej, triceps, przedni akton barku",
            listOf("1. Chwyć poręcze, barki w dół (od uszu), tułów lekko pochylony.", "2. Zejdź do ok. 90° w łokciach i wypchnij ciało w górę."),
            listOf("Barki z dala od uszu.", "Nie schodź głębiej niż komfortowo w barku.", "Kontroluj tempo, bez bujania."),
            "Pompki na poręczach dipy technika", joints = setOf(SHOULDER, ELBOW), secondary = listOf(TRICEPS), aliases = listOf("Pompki na poręczach (Dipy)")),
        ex("chest_fly_machine", "Rozpiętki na maszynie (Butterfly)", CHEST, ISOLATION, GYM, 0.3f, listOf("incline_db"),
            listOf("Butterfly", "Dumbbell Flyes"), "Mięsień piersiowy większy",
            listOf("1. Oprzyj plecy, rączki na wysokości klatki.", "2. Zbliż ramiona przed klatką z lekko ugiętymi łokciami i wróć powoli."),
            listOf("Lekko ugięte łokcie przez cały ruch.", "Nie cofaj łokci za linię pleców.", "Zatrzymaj na sekundę przy spięciu."),
            "Rozpiętki na maszynie butterfly technika", aliases = listOf("Rozpiętki na maszynie (Butterfly)")),
        ex("pushup", "Pompki", CHEST, COMPOUND, HOME, 0f, listOf("bench_db"),
            listOf("Pushups"), "Mięsień piersiowy większy, triceps, przedni akton barków",
            listOf("1. Dłonie na szerokość nieco większą niż barki, ciało w linii prostej.", "2. Opuść klatkę do ziemi i wypchnij z wydechem."),
            listOf("Brzuch i pośladki napięte — ciało jak deska.", "Łokcie ok. 45° od tułowia.", "Pełny zakres ruchu."),
            "Pompki prawidłowa technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS, SHOULDERS)),

        // ---------- PLECY ----------
        ex("row_bb", "Wiosłowanie sztangą w opadzie", BACK, COMPOUND, GYM, 0.4f, listOf("row_db", "cable_row"),
            listOf("Bent Over Barbell Row"), "Mięsień najszerszy grzbietu, czworoboczny, równoległoboczny",
            listOf("1. Pochyl tułów ok. 45°, plecy proste, brzuch napięty.", "2. Przyciągnij sztangę do dolnej części brzucha i opuść powoli."),
            listOf("Łokcie blisko ciała.", "Nie szarp ciężaru prostowaniem pleców.", "Zatrzymaj na sekundę przy spięciu łopatek."),
            "Wiosłowanie sztangą w opadzie technika", joints = setOf(LOWER_BACK), secondary = listOf(BICEPS), aliases = listOf("Wiosłowanie sztangą w opadzie")),
        ex("row_db", "Wiosłowanie hantlem jednorącz", BACK, COMPOUND, DUMBBELLS, 0.2f, listOf("cable_row", "row_backpack"),
            listOf("One-Arm Dumbbell Row"), "Mięsień najszerszy grzbietu, równoległoboczny, tylny akton barku",
            listOf("1. Oprzyj dłoń i kolano o ławkę, plecy równolegle do podłogi.", "2. Przyciągnij hantel po łuku do biodra i opuść powoli."),
            listOf("Prowadź łokieć do biodra, nie do sufitu.", "Biodra i barki nieruchome.", "Pełne rozciągnięcie łopatki na dole."),
            "Wiosłowanie hantlem jednorącz technika", secondary = listOf(BICEPS), aliases = listOf("Wiosłowanie hantlem jednorącz")),
        ex("lat_pulldown", "Ściąganie drążka wyciągu górnego", BACK, COMPOUND, GYM, 0.45f, listOf("pullup", "cable_row"),
            listOf("Wide-Grip Lat Pulldown"), "Mięsień najszerszy grzbietu, obły większy",
            listOf("1. Chwyć drążek nieco szerzej niż barki, lekko odchyl tułów.", "2. Ściągnij drążek do górnej części klatki i kontroluj powrót."),
            listOf("Najpierw opuść barki, potem zginaj łokcie.", "Drążek do klatki, nie za kark.", "Bez bujania tułowiem."),
            "Ściąganie drążka wyciągu górnego technika", secondary = listOf(BICEPS), aliases = listOf("Ściąganie drążka wyciągu górnego")),
        ex("cable_row", "Przyciąganie linki wyciągu dolnego", BACK, COMPOUND, GYM, 0.4f, listOf("row_db", "lat_pulldown"),
            listOf("Seated Cable Rows"), "Środek pleców (równoległoboczny, czworoboczny), najszerszy grzbietu",
            listOf("1. Usiądź z lekko ugiętymi kolanami, plecy proste.", "2. Przyciągnij uchwyt do brzucha, ściągając łopatki, i wróć powoli."),
            listOf("Tułów nieruchomy — pracują łopatki i ramiona.", "Klatka wypięta.", "Pełne wyprostowanie ramion w powrocie."),
            "Przyciąganie linki wyciągu dolnego siedząc technika", secondary = listOf(BICEPS), aliases = listOf("Przyciąganie linki wyciągu dolnego")),
        ex("pullup", "Podciąganie na drążku", BACK, COMPOUND, GYM, 0f, listOf("lat_pulldown", "row_db"),
            listOf("Pullups"), "Mięsień najszerszy grzbietu, biceps, brzuch",
            listOf("1. Zawiśnij na drążku, zacznij od ściągnięcia łopatek w dół.", "2. Podciągnij klatkę do drążka i opuszczaj kontrolowanie."),
            listOf("Start od łopatek, nie od ramion.", "Bez bujania nogami.", "Pełne wyprostowanie ramion na dole."),
            "Podciąganie na drążku technika", joints = setOf(SHOULDER, ELBOW), secondary = listOf(BICEPS), aliases = listOf("Podciąganie na drążku")),
        ex("row_backpack", "Wiosłowanie z plecakiem", BACK, COMPOUND, HOME, 0.1f, listOf("row_db"),
            listOf("Bent Over Two-Dumbbell Row"), "Mięsień najszerszy grzbietu, równoległoboczny",
            listOf("1. Pochyl tułów, plecy proste, plecak (lub inny ciężar) w dłoniach.", "2. Przyciągnij ciężar do brzucha i opuść powoli."),
            listOf("Plecy proste, brzuch napięty.", "Łokcie blisko ciała.", "Powoli w dół."),
            "Wiosłowanie z plecakiem w opadzie", joints = setOf(LOWER_BACK), secondary = listOf(BICEPS)),

        // ---------- BARKI ----------
        ex("ohp_bb", "Wyciskanie żołnierskie (OHP)", SHOULDERS, COMPOUND, GYM, 0.3f, listOf("ohp_db", "lateral_raise"),
            listOf("Standing Military Press"), "Mięśnie naramienne, triceps, górna część klatki",
            listOf("1. Napnij brzuch i pośladki, łokcie lekko przed tułowiem.", "2. Wyciśnij sztangę pionowo nad głowę i opuść w 2 sekundy."),
            listOf("Brzuch i pośladki napięte — bez wyginania lędźwi.", "Głowa lekko cofnięta, sztanga pionowo.", "Płynny oddech."),
            "Wyciskanie żołnierskie OHP technika", joints = setOf(SHOULDER, LOWER_BACK), secondary = listOf(TRICEPS), aliases = listOf("Wyciskanie żołnierskie (OHP)")),
        ex("ohp_db", "Wyciskanie hantli siedząc", SHOULDERS, COMPOUND, DUMBBELLS, 0.15f, listOf("lateral_raise", "ohp_bb"),
            listOf("Dumbbell Shoulder Press"), "Mięśnie naramienne, triceps",
            listOf("1. Usiądź z oparciem, hantle na wysokości barków.", "2. Wyciśnij nad głowę i opuść kontrolowanie."),
            listOf("Plecy oparte, brzuch napięty.", "Przedramiona pionowo.", "Bez zderzania hantli na górze."),
            "Wyciskanie hantli siedząc technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS), aliases = listOf("Wyciskanie hantli siedząc")),
        ex("lateral_raise", "Wznosy hantli bokiem", SHOULDERS, ISOLATION, DUMBBELLS, 0.07f, listOf("face_pull", "ohp_db"),
            listOf("Side Lateral Raise"), "Środkowy akton mięśnia naramiennego",
            listOf("1. Stań prosto, hantle przy tułowiu, łokcie lekko ugięte.", "2. Unieś ramiona na boki do wysokości barków i opuść powoli."),
            listOf("Nie zadzieraj barków do uszu.", "Bez bujania biodrami.", "Powoli w dół."),
            "Wznosy hantli bokiem technika", aliases = listOf("Wznosy hantli bokiem")),
        ex("face_pull", "Face Pull", SHOULDERS, ISOLATION, GYM, 0.2f, listOf("lateral_raise"),
            listOf("Face Pull", "Reverse Flyes"), "Tylny akton barku, mięśnie międzyłopatkowe",
            listOf("1. Linka na wysokości twarzy, chwyć sznur.", "2. Przyciągnij końce do uszu, rotując dłonie na zewnątrz."),
            listOf("Łokcie wysoko.", "Zatrzymaj na sekundę z tyłu.", "Lekki ciężar, pełna kontrola."),
            "Face Pull technika", aliases = listOf("Odwrotne rozpiętki / Face Pull")),
        ex("pike_pushup", "Pompki pikes (barki)", SHOULDERS, COMPOUND, HOME, 0f, listOf("lateral_raise"),
            listOf("Pushups"), "Mięśnie naramienne, triceps",
            listOf("1. Biodra wysoko, ciało w kształcie odwróconego V.", "2. Opuść głowę między dłonie i wypchnij w górę."),
            listOf("Biodra wysoko przez cały ruch.", "Łokcie lekko na zewnątrz.", "Kontrola w dół."),
            "Pompki pike technika", joints = setOf(SHOULDER), secondary = listOf(TRICEPS)),

        // ---------- CZWOROGŁOWE ----------
        ex("squat_bb", "Przysiad ze sztangą", QUADS, COMPOUND, GYM, 0.6f, listOf("leg_press", "box_squat", "goblet_squat"),
            listOf("Barbell Squat"), "Mięśnie czworogłowe, pośladkowe, prostowniki grzbietu",
            listOf("1. Sztanga na plecach, stopy na szerokość barków lub nieco szerzej.", "2. Zejdź kontrolowanie, utrzymując neutralne plecy, i wstań z wydechem."),
            listOf("Kolana w linii palców stóp.", "Brzuch napięty, plecy neutralne.", "Pięty na podłożu."),
            "Przysiad ze sztangą technika", joints = setOf(KNEE, LOWER_BACK), secondary = listOf(GLUTES), aliases = listOf("Przysiad ze sztangą")),
        ex("box_squat", "Przysiad do ławki (Box Squat)", QUADS, COMPOUND, GYM, 0.5f, listOf("leg_press", "goblet_squat"),
            listOf("Box Squat"), "Mięśnie czworogłowe, pośladkowe",
            listOf("1. Ustaw ławkę za sobą na wysokości, do której komfortowo schodzisz.", "2. Cofnij biodra, usiądź lekko na ławce bez rozluźniania brzucha i wstań."),
            listOf("Brzuch napięty na ławce.", "Kolana w linii palców.", "Wstawaj dynamicznie z pięt."),
            "Box squat przysiad do ławki technika", joints = setOf(KNEE), secondary = listOf(GLUTES), aliases = listOf("Box Squat płytki do ławki (Bezpieczne kolana)")),
        ex("leg_press", "Wypychanie nóg na suwnicy (Leg Press)", QUADS, COMPOUND, GYM, 0.8f, listOf("squat_bb", "goblet_squat"),
            listOf("Leg Press"), "Mięśnie czworogłowe, pośladkowe",
            listOf("1. Plecy i miednica oparte, stopy na platformie na szerokość barków.", "2. Opuść platformę kontrolowanie i wypchnij bez blokowania kolan."),
            listOf("Miednica przyklejona do oparcia.", "Kolana w linii palców.", "Nie blokuj kolan na górze."),
            "Leg press technika", joints = setOf(KNEE), secondary = listOf(GLUTES)),
        ex("goblet_squat", "Przysiad z hantlem (Goblet)", QUADS, COMPOUND, DUMBBELLS, 0.25f, listOf("bulgarian_split"),
            listOf("Goblet Squat"), "Mięśnie czworogłowe, pośladkowe, brzuch",
            listOf("1. Trzymaj hantel przy klatce, stopy na szerokość barków.", "2. Zejdź w dół z prostymi plecami i wstań z wydechem."),
            listOf("Hantel blisko klatki.", "Łokcie między kolanami na dole.", "Pięty na podłożu."),
            "Goblet squat technika", joints = setOf(KNEE), secondary = listOf(GLUTES)),
        ex("bulgarian_split", "Przysiad bułgarski", QUADS, COMPOUND, HOME, 0f, listOf("goblet_squat"),
            listOf("Split Squat with Dumbbells"), "Mięśnie czworogłowe, pośladkowe",
            listOf("1. Tylna noga oparta na ławce lub krześle, przednia wysunięta.", "2. Opuść biodra pionowo w dół i wstań, pracując przednią nogą."),
            listOf("Tułów lekko pochylony.", "Kolano przedniej nogi w linii palców.", "Krok na tyle długi, by pięta nie odrywała się."),
            "Przysiad bułgarski technika", joints = setOf(KNEE), secondary = listOf(GLUTES)),

        // ---------- DWUGŁOWE UDA ----------
        ex("rdl_bb", "Martwy ciąg rumuński (RDL)", HAMSTRINGS, COMPOUND, GYM, 0.6f, listOf("rdl_db", "leg_curl"),
            listOf("Romanian Deadlift", "Stiff-Legged Barbell Deadlift"), "Dwugłowe uda, pośladkowe wielkie, prostowniki grzbietu",
            listOf("1. Stań na szerokość bioder, sztanga blisko ud, kolana lekko ugięte.", "2. Wypchnij biodra w tył, prowadząc sztangę po udach, i wróć zaciskając pośladki."),
            listOf("Kąt w kolanach stały — to ruch w biodrach.", "Sztanga blisko nóg.", "Plecy neutralne, bez wstrzymywania oddechu."),
            "Martwy ciąg rumuński RDL technika", joints = setOf(LOWER_BACK), secondary = listOf(GLUTES), aliases = listOf("Martwy ciąg rumuński (RDL)")),
        ex("rdl_db", "Martwy ciąg rumuński z hantlami", HAMSTRINGS, COMPOUND, DUMBBELLS, 0.25f, listOf("single_leg_rdl", "leg_curl"),
            listOf("Romanian Deadlift With Dumbbells"), "Dwugłowe uda, pośladkowe wielkie",
            listOf("1. Hantle przy udach, kolana lekko ugięte.", "2. Cofnij biodra, prowadź hantle po nogach i wróć."),
            listOf("Ruch z bioder, nie z pleców.", "Hantle blisko nóg.", "Rozciągnięcie z tyłu ud wyznacza głębokość."),
            "Martwy ciąg rumuński z hantlami technika", joints = setOf(LOWER_BACK), secondary = listOf(GLUTES)),
        ex("leg_curl", "Uginanie nóg leżąc (Dwugłowe)", HAMSTRINGS, ISOLATION, GYM, 0.35f, listOf("back_extension", "rdl_bb"),
            listOf("Lying Leg Curls"), "Dwugłowe uda (kulszowo-goleniowe)",
            listOf("1. Oś maszyny na linii kolan, wałek nad piętami.", "2. Ugnij nogi do pośladków i opuść powoli (2–3 s)."),
            listOf("Biodra przyklejone do ławki.", "Powolna faza opuszczania.", "Pełny zakres ruchu."),
            "Uginanie nóg leżąc na maszynie technika", aliases = listOf("Uginanie nóg leżąc (Dwugłowe)")),
        ex("back_extension", "Wznosy tułowia na ławce rzymskiej", HAMSTRINGS, ISOLATION, GYM, 0f, listOf("leg_curl", "rdl_bb"),
            listOf("Hyperextensions (Back Extensions)"), "Dwugłowe uda, pośladkowe, prostowniki grzbietu",
            listOf("1. Podparcie poniżej kolców biodrowych, ruch w biodrach.", "2. Opuść tułów z prostymi plecami i wróć, napinając pośladki."),
            listOf("Ruch w biodrach, nie w lędźwiach.", "Bez przeprostu na górze.", "Kontrolowane tempo."),
            "Wznosy tułowia na ławce rzymskiej technika", joints = setOf(LOWER_BACK), secondary = listOf(GLUTES), aliases = listOf("Wznosy tułowia na ławce rzymskiej")),
        ex("single_leg_rdl", "Martwy ciąg na jednej nodze", HAMSTRINGS, COMPOUND, HOME, 0f, listOf("rdl_db"),
            listOf("Single Leg Deadlift"), "Dwugłowe uda, pośladkowe, stabilizatory",
            listOf("1. Stań na jednej nodze, kolano lekko ugięte.", "2. Pochyl tułów, odprowadzając drugą nogę w tył, i wróć."),
            listOf("Biodra ustawione równolegle do podłogi.", "Wzrok na punkcie przed sobą.", "Powoli, z kontrolą równowagi."),
            "Martwy ciąg na jednej nodze technika", joints = setOf(LOWER_BACK), secondary = listOf(GLUTES)),

        // ---------- POŚLADKI ----------
        ex("hip_thrust", "Hip Thrust ze sztangą (Biodra)", GLUTES, COMPOUND, GYM, 0.6f, listOf("hip_thrust_db", "glute_bridge"),
            listOf("Barbell Hip Thrust", "Barbell Glute Bridge"), "Pośladkowe wielkie, dwugłowe uda",
            listOf("1. Górna część pleców o brzeg ławki, sztanga na biodrach.", "2. Wypchnij biodra do linii tułowia z udami i przytrzymaj sekundę."),
            listOf("Broda przyciągnięta, żebra schowane.", "Kąt w kolanach ok. 90° na górze.", "Spięcie pośladków na górze."),
            "Hip thrust ze sztangą technika", secondary = listOf(HAMSTRINGS), aliases = listOf("Hip Thrust ze sztangą (Biodra)")),
        ex("hip_thrust_db", "Hip Thrust z hantlem", GLUTES, COMPOUND, DUMBBELLS, 0.3f, listOf("glute_bridge"),
            listOf("Barbell Glute Bridge"), "Pośladkowe wielkie",
            listOf("1. Górna część pleców o ławkę, hantel na biodrach.", "2. Wypchnij biodra w górę i opuść kontrolowanie."),
            listOf("Spięcie pośladków na górze.", "Żebra schowane.", "Stopy stabilnie na podłożu."),
            "Hip thrust z hantlem technika", secondary = listOf(HAMSTRINGS)),
        ex("glute_bridge", "Mostek biodrowy", GLUTES, ISOLATION, HOME, 0f, listOf("hip_thrust_db"),
            listOf("Barbell Glute Bridge"), "Pośladkowe wielkie",
            listOf("1. Leżąc, stopy blisko pośladków.", "2. Unieś biodra, zaciskając pośladki, i opuść powoli."),
            listOf("Pięty dociskają podłoże.", "Bez wyginania lędźwi na górze.", "Przytrzymaj sekundę."),
            "Mostek biodrowy glute bridge technika", secondary = listOf(HAMSTRINGS)),
        ex("hip_abduction", "Odwodzenie nóg na maszynie (Pośladki)", GLUTES, ISOLATION, GYM, 0.4f, listOf("glute_bridge"),
            listOf("Thigh Abductor", "Hip Abduction"), "Pośladkowy średni i mały",
            listOf("1. Usiądź stabilnie, poduszki po zewnętrznej stronie kolan.", "2. Rozwiedź nogi, przytrzymaj sekundę i wróć powoli."),
            listOf("Plecy oparte.", "Bez szarpania.", "Powolny powrót."),
            "Odwodzenie nóg na maszynie technika", aliases = listOf("Odwodzenie nóg na maszynie (Pośladki)")),

        // ---------- BICEPS ----------
        ex("curl_db", "Uginanie ramion ze sztangą/hantlami", BICEPS, ISOLATION, DUMBBELLS, 0.1f, listOf("hammer_curl", "curl_backpack"),
            listOf("Dumbbell Bicep Curl", "Barbell Curl"), "Biceps, przedramię",
            listOf("1. Stań prosto, łokcie przy tułowiu.", "2. Ugnij ramiona bez bujania i opuść w 2 sekundy."),
            listOf("Łokcie nieruchome przy tułowiu.", "Bez bujania plecami.", "Kontrolowana faza opuszczania."),
            "Uginanie ramion z hantlami technika", aliases = listOf("Uginanie ramion ze sztangą/hantlami")),
        ex("hammer_curl", "Uginanie młotkowe", BICEPS, ISOLATION, DUMBBELLS, 0.1f, listOf("curl_db"),
            listOf("Hammer Curls"), "Mięsień ramienny, ramienno-promieniowy, biceps",
            listOf("1. Chwyt neutralny (kciuki w górę), łokcie przy tułowiu.", "2. Ugnij ramiona i opuść powoli."),
            listOf("Kciuki skierowane w górę.", "Łokcie przy tułowiu.", "Bez bujania."),
            "Uginanie młotkowe technika", aliases = listOf("Uginanie młotkowe")),
        ex("curl_backpack", "Uginanie ramion z plecakiem", BICEPS, ISOLATION, HOME, 0.05f, listOf("curl_db"),
            listOf("Dumbbell Bicep Curl"), "Biceps",
            listOf("1. Trzymaj plecak za uchwyt lub pod spodem, łokcie przy tułowiu.", "2. Ugnij ramiona i opuść powoli."),
            listOf("Łokcie przy tułowiu.", "Bez bujania.", "Powoli w dół."),
            "Uginanie ramion z plecakiem"),

        // ---------- TRICEPS ----------
        ex("triceps_pushdown", "Prostowanie ramion na wyciągu (Triceps)", TRICEPS, ISOLATION, GYM, 0.25f, listOf("skullcrusher", "bench_dip"),
            listOf("Triceps Pushdown", "Triceps Pushdown - Rope Attachment"), "Triceps (mięsień trójgłowy ramienia)",
            listOf("1. Łokcie przy żebrach, uchwyt wyciągu na wysokości klatki.", "2. Wyprostuj przedramiona w dół i wróć do ok. 85° w łokciu."),
            listOf("Łokcie nieruchome.", "Pełne wyprostowanie na dole.", "Bez bujania tułowiem."),
            "Prostowanie ramion na wyciągu triceps technika", joints = setOf(ELBOW), aliases = listOf("Prostowanie ramion na wyciągu (Triceps)")),
        ex("skullcrusher", "Wyciskanie francuskie", TRICEPS, ISOLATION, DUMBBELLS, 0.15f, listOf("triceps_pushdown", "bench_dip"),
            listOf("EZ-Bar Skullcrusher", "Lying Triceps Press"), "Głowa długa tricepsa",
            listOf("1. Leżąc, ciężar nad klatką, ramiona lekko odchylone za głowę.", "2. Ugnij same łokcie i wyprostuj."),
            listOf("Ruszają się tylko przedramiona.", "Ciężar prowadź lekko za głowę.", "Kontrolowane tempo."),
            "Wyciskanie francuskie technika", joints = setOf(ELBOW), aliases = listOf("Wyciskanie francuskie")),
        ex("bench_dip", "Pompki tyłem na ławce", TRICEPS, ISOLATION, HOME, 0f, listOf("skullcrusher"),
            listOf("Bench Dips"), "Triceps, przedni akton barku",
            listOf("1. Dłonie na krawędzi ławki lub krzesła za plecami, nogi wyprostowane.", "2. Ugnij łokcie do ok. 90° i wyprostuj."),
            listOf("Plecy blisko ławki.", "Łokcie do tyłu, nie na boki.", "Nie schodź głębiej niż komfortowo w barku."),
            "Pompki tyłem na ławce triceps", joints = setOf(SHOULDER, ELBOW)),

        // ---------- ŁYDKI ----------
        ex("calf_raise", "Wspięcia na palce (Łydki)", CALVES, ISOLATION, HOME, 0f, listOf("calf_raise_db", "calf_raise_single"),
            listOf("Standing Calf Raises"), "Brzuchaty i płaszczkowaty łydki",
            listOf("1. Przednia część stóp na podwyższeniu, pięty nisko.", "2. Wyjdź wysoko na palce, zatrzymaj sekundę i opuść powoli."),
            listOf("Pełne rozciągnięcie na dole.", "Zatrzymanie na górze.", "Kolana odblokowane, bez bujania."),
            "Wspięcia na palce łydki technika", aliases = listOf("Wspięcia na palce (Łydki)")),
        ex("calf_raise_db", "Wspięcia na palce z hantlami", CALVES, ISOLATION, DUMBBELLS, 0.15f, listOf("calf_raise", "calf_raise_single"),
            listOf("Standing Calf Raises"), "Brzuchaty i płaszczkowaty łydki",
            listOf("1. Hantle w dłoniach, przednia część stóp na podwyższeniu.", "2. Wyjdź na palce, zatrzymaj sekundę i opuść do pełnego rozciągnięcia."),
            listOf("Pełny zakres: nisko i wysoko.", "Zatrzymanie na górze.", "Bez bujania."),
            "Wspięcia na palce z hantlami technika"),
        ex("calf_raise_single", "Wspięcia na palce na jednej nodze", CALVES, ISOLATION, HOME, 0f, listOf("calf_raise", "calf_raise_db"),
            listOf("Standing Calf Raises"), "Brzuchaty i płaszczkowaty łydki",
            listOf("1. Stań na jednej nodze na stopniu, ręką złap oparcie.", "2. Wyjdź na palce, zatrzymaj i opuść powoli."),
            listOf("Jedna noga naraz, pełny zakres.", "Oparcie tylko dla równowagi.", "Powoli w dół."),
            "Wspięcia na palce na jednej nodze technika"),

        // ---------- BRZUCH ----------
        ex("cable_crunch", "Allahy / Spięcia brzucha", ABS, ISOLATION, GYM, 0.25f, listOf("crunch"),
            listOf("Cable Crunch", "Ab Crunch Machine"), "Mięsień prosty brzucha",
            listOf("1. Uklęknij przed wyciągiem (na macie), sznur przy skroniach.", "2. Zwiń kręgosłup w dół („żebra do bioder”) i wróć powoli."),
            listOf("Ruch w kręgosłupie, nie w biodrach.", "Bez siadania pośladkami na pięty.", "Wydech przy zwijaniu."),
            "Allahy spięcia brzucha na wyciągu technika", aliases = listOf("Allahy / Spięcia brzucha")),
        ex("crunch", "Spięcia brzucha (crunch)", ABS, ISOLATION, HOME, 0f, listOf("cable_crunch"),
            listOf("Crunches"), "Mięsień prosty brzucha",
            listOf("1. Leżąc, kolana ugięte, ręce przy skroniach.", "2. Unieś łopatki od podłoża, zwijając tułów, i opuść powoli."),
            listOf("Nie ciągnij szyi rękami.", "Dolne plecy dociśnięte.", "Wydech przy unoszeniu."),
            "Spięcia brzucha crunch technika")
    )

    val byId: Map<String, Exercise> = all.associateBy { it.id }

    private val byAlias: Map<String, Exercise> = buildMap {
        for (e in all) {
            put(NameNorm.of(e.namePl), e)
            e.aliases.forEach { put(NameNorm.of(it), e) }
        }
    }

    fun get(id: String): Exercise? = byId[id]

    /** Dopasowanie po DOKŁADNEJ nazwie (bez rozróżniania wielkości liter) lub aliasie — nigdy po podciągach. */
    fun resolve(name: String): Exercise? = byAlias[NameNorm.of(name)]

    /** Wszystkie nazwy (kanoniczna + dawne) wraz z id — do migracji historii serii. */
    fun legacyNameToId(): List<Pair<String, String>> =
        all.flatMap { e -> (listOf(e.namePl) + e.aliases).distinct().map { it to e.id } }

    fun byGroup(group: MuscleGroup): List<Exercise> = all.filter { it.group == group }

    /** Ćwiczenia dostępne przy danym sprzęcie (HOME < DUMBBELLS < GYM). */
    fun available(tier: EquipmentTier, blocked: Set<Joint> = emptySet()): List<Exercise> =
        all.filter { it.tier <= tier && it.jointStress.none { j -> j in blocked } }
}
