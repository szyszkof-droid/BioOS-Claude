package com.bioos.core.ai

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.nutrition.EstimateSource
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Szacunki OFFLINE z małego katalogu polskich produktów (fallback, gdy AI jest niedostępne) oraz proste parsery tekstu.
 * To są SZACUNKI, nie dane referencyjne — wpisy z tego źródła są oznaczane jako „do potwierdzenia”.
 */
private data class FoodPer100g(
    val keywords: List<String>, val defaultGrams: Double,
    val kcal: Int, val prot: Int, val fat: Int, val carbs: Int, val fiber: Int,
    val potMg: Int, val magMg: Int, val sodMg: Int, val zincMg: Float, val selMcg: Int, val vitDIu: Int, val omega3Mg: Int
)


object OfflineMeals {
    private val polishFoodCatalog = listOf(
        FoodPer100g(listOf("piwo", "piwa", "browar", "lager", "ipa", "porter", "bock", "super bock", "lech", "żywiec", "zywiec", "tyskie", "perła", "perla", "heineken", "carlsberg"), 500.0, 44, 1, 0, 4, 0, 40, 8, 4, 0.1f, 1, 0, 0),
        FoodPer100g(listOf("wino", "wina"), 150.0, 83, 0, 0, 3, 0, 110, 10, 5, 0.1f, 0, 0, 0),
        FoodPer100g(listOf("wódk", "wodk", "whisky", "rum", "gin"), 50.0, 231, 0, 0, 0, 0, 1, 0, 1, 0f, 0, 0, 0),
        FoodPer100g(listOf("cola", "pepsi", "napój", "napoj", "sok", "energetyk"), 250.0, 42, 0, 0, 10, 0, 10, 2, 10, 0f, 0, 0, 0),
        FoodPer100g(listOf("miód", "miod", "miodu", "dżem", "dzem", "syrop"), 25.0, 304, 0, 0, 82, 0, 52, 2, 4, 0.2f, 1, 0, 0),
        FoodPer100g(listOf("mąk", "mak", "mąka", "mąki", "maki"), 40.0, 345, 11, 2, 71, 4, 140, 35, 2, 1.0f, 15, 0, 0),
        FoodPer100g(listOf("frytk", "frytek", "frytki"), 150.0, 290, 3, 14, 36, 3, 580, 33, 210, 0.5f, 1, 0, 0),
        FoodPer100g(listOf("ziemniak", "kartof", "pyry"), 250.0, 77, 2, 0, 17, 2, 420, 23, 10, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("batat"), 200.0, 86, 2, 0, 20, 3, 337, 25, 55, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("lody", "lodów", "lodow", "gałk", "galk"), 100.0, 207, 4, 11, 24, 1, 190, 14, 80, 0.6f, 3, 10, 0),
        FoodPer100g(listOf("jaj"), 55.0, 143, 13, 10, 1, 0, 138, 12, 142, 1.3f, 30, 82, 75),
        FoodPer100g(listOf("tofu", "soj", "soczewic", "ciecierzyc", "hummus", "fasol"), 180.0, 125, 12, 6, 6, 4, 320, 55, 20, 1.5f, 12, 0, 0),
        FoodPer100g(listOf("skyr"), 150.0, 64, 12, 0, 4, 0, 150, 12, 45, 0.6f, 3, 0, 0),
        FoodPer100g(listOf("twaróg", "twarog", "biały ser", "bialy ser", "serka biał", "serka bial"), 150.0, 98, 18, 2, 3, 0, 140, 15, 45, 0.9f, 6, 5, 0),
        FoodPer100g(listOf("wiejski"), 200.0, 97, 11, 5, 2, 0, 105, 10, 330, 0.6f, 8, 5, 0),
        FoodPer100g(listOf("ser żółty", "ser zolty", "gouda", "edam", "cheddar", "mozzarell", "halloumi"), 40.0, 330, 25, 25, 1, 0, 85, 28, 650, 3.2f, 15, 20, 0),
        FoodPer100g(listOf("wpc", "odżywk", "odzywk", "izolat", "białko", "bialko", "shake"), 30.0, 385, 78, 6, 6, 0, 450, 65, 180, 1.5f, 15, 0, 0),
        FoodPer100g(listOf("kurczak", "indy", "pierś", "piers", "filet z kur"), 180.0, 110, 22, 2, 0, 0, 310, 32, 65, 1.0f, 22, 0, 25),
        FoodPer100g(listOf("woł", "wolow", "stek", "tatar"), 180.0, 185, 22, 11, 0, 0, 340, 24, 70, 4.8f, 20, 10, 40),
        FoodPer100g(listOf("schab", "wieprz", "szynk", "polędwic", "poledwic"), 150.0, 145, 21, 7, 0, 0, 350, 24, 450, 2.2f, 25, 10, 15),
        FoodPer100g(listOf("kiełbas", "kielbas", "kabanos", "parówk", "parowk", "boczek"), 100.0, 285, 15, 24, 1, 0, 240, 16, 950, 2.0f, 18, 15, 0),
        FoodPer100g(listOf("łosoś", "losos", "makrel", "śledź", "sledz"), 130.0, 208, 20, 13, 0, 0, 360, 30, 90, 0.8f, 36, 520, 1800),
        FoodPer100g(listOf("tuńczyk", "tunczyk", "dorsz", "ryb", "mintaj"), 130.0, 110, 24, 1, 0, 0, 300, 32, 320, 0.9f, 65, 80, 250),
        FoodPer100g(listOf("płatki", "platki", "owsian", "musli", "granola"), 70.0, 370, 13, 7, 62, 10, 380, 135, 10, 3.2f, 26, 0, 0),
        FoodPer100g(listOf("ryż", "ryz", "kasz", "makaron", "kuskus", "pęczak"), 100.0, 350, 9, 2, 74, 4, 180, 65, 10, 1.6f, 12, 0, 0),
        FoodPer100g(listOf("chleb", "kromk", "bułk", "bulk", "kajzerk", "graham", "tost", "bagietk", "tortill"), 70.0, 250, 8, 2, 49, 6, 210, 52, 450, 1.6f, 15, 0, 0),
        FoodPer100g(listOf("banan"), 120.0, 89, 1, 0, 23, 3, 358, 27, 1, 0.2f, 1, 0, 0),
        FoodPer100g(listOf("jabłk", "jablk", "gruszk", "pomarańcz", "mandaryn", "owoc", "truskawk", "borówk", "jagod", "malin"), 150.0, 52, 1, 0, 13, 3, 140, 10, 2, 0.1f, 0, 0, 0),
        FoodPer100g(listOf("awokado"), 100.0, 160, 2, 15, 8, 7, 485, 29, 7, 0.6f, 0, 0, 110),
        FoodPer100g(listOf("pestk", "dyni", "słonecznik", "slonecznik"), 25.0, 560, 29, 46, 12, 6, 800, 550, 15, 7.8f, 9, 0, 100),
        FoodPer100g(listOf("brazylij"), 15.0, 656, 14, 66, 12, 8, 659, 376, 3, 4.1f, 1900, 0, 20),
        FoodPer100g(listOf("orzech", "migdał", "migdal", "nerkowc", "masło orzech", "maslo orzech"), 30.0, 600, 20, 52, 16, 8, 650, 240, 10, 3.1f, 8, 0, 500),
        FoodPer100g(listOf("oliw", "olej"), 10.0, 884, 0, 100, 0, 0, 1, 0, 2, 0f, 0, 0, 700),
        FoodPer100g(listOf("masł", "maslo", "masle"), 12.0, 717, 1, 81, 1, 0, 24, 2, 11, 0.1f, 1, 60, 300),
        FoodPer100g(listOf("kakao", "czekolad"), 20.0, 520, 12, 32, 42, 12, 1100, 320, 20, 4.5f, 10, 0, 0),
        FoodPer100g(listOf("mleko", "kefir", "maślank", "maslank", "jogurt"), 200.0, 52, 3, 2, 5, 0, 150, 12, 45, 0.4f, 3, 5, 0),
        FoodPer100g(listOf("pomidor", "ogórek", "ogorek", "papryk", "broku", "szpinak", "warzyw", "sałat", "salat", "kapust", "kalafior"), 180.0, 26, 2, 0, 5, 2, 260, 18, 15, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("pizz", "kebab", "burger", "zapiekank", "tacos"), 320.0, 255, 11, 11, 28, 2, 220, 28, 620, 1.6f, 14, 5, 0),
        FoodPer100g(listOf("pierog", "naleśnik", "nalesnik", "kopytk", "kluski"), 250.0, 210, 7, 6, 32, 2, 160, 22, 380, 0.9f, 10, 5, 0),
        FoodPer100g(listOf("kotlet", "schabowy", "mielony"), 150.0, 240, 18, 15, 9, 1, 310, 24, 420, 2.1f, 20, 10, 0),
        FoodPer100g(listOf("zup", "rosół", "rosol", "pomidorow", "żurek", "zurek", "barszcz"), 350.0, 55, 3, 2, 6, 1, 140, 12, 350, 0.4f, 4, 0, 0)
    )

    fun createPortionLogFromSavedDish(dayKey: String, dish: SavedDishEntity, eatenGrams: Int): NutritionLogEntity {
        val safeTotal = dish.totalWeightGrams.coerceAtLeast(1)
        val ratio = (eatenGrams.toDouble() / safeTotal.toDouble()).coerceIn(0.01, 10.0)
        return NutritionLogEntity(
            dayKey = dayKey,
            timestampMs = System.currentTimeMillis(),
            mealDescription = "${dish.dishName} (porcja ${eatenGrams}g z ${safeTotal}g)",
            calories = (dish.totalCalories * ratio).roundToInt(),
            proteinG = (dish.totalProteinG * ratio).roundToInt(),
            fatG = (dish.totalFatG * ratio).roundToInt(),
            carbsG = (dish.totalCarbsG * ratio).roundToInt(),
            fiberG = (dish.totalFiberG * ratio).roundToInt(),
            potassiumMg = (dish.totalPotassiumMg * ratio).roundToInt(),
            magnesiumMg = (dish.totalMagnesiumMg * ratio).roundToInt(),
            sodiumMg = (300 * ratio).roundToInt(),
            zincMg = (dish.totalZincMg * ratio).toFloat(),
            seleniumMcg = (dish.totalSeleniumMcg * ratio).roundToInt(),
            vitaminDIu = 0,
            omega3Mg = 0,
            needsAiSync = false,
            // porcja dziedziczy status dania: szacunek dania pozostaje szacunkiem w każdej porcji
            estimateSource = dish.estimateSource, estimateConfirmed = dish.estimateConfirmed
        )
    }

    fun splitRecipeTextIntoStepsOffline(rawRecipe: String): List<String> {
        val lines = rawRecipe.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bulletLines = lines.filter { it.startsWith("•") || it.startsWith("-") || it.startsWith("*") || Regex("^\\d+\\s*(g|gr|ml|szklank|łyż|szt|jaj)").containsMatchIn(it.lowercase()) }
        val numberedSteps = lines.filter { Regex("^\\d+\\.").containsMatchIn(it) || it.lowercase().startsWith("krok") }

        val result = mutableListOf<String>()
        if (bulletLines.isNotEmpty()) {
            val allIng = bulletLines.joinToString(", ") { it.trimStart('•', '-', '*', ' ') }
            result.add("Przygotuj wszystkie składniki: $allIng.")
        }
        if (numberedSteps.isNotEmpty()) {
            numberedSteps.forEach { st ->
                result.add(st.replace(Regex("^\\d+\\.\\s*"), ""))
            }
        } else {
            lines.filter { it !in bulletLines && !it.lowercase().startsWith("składniki") && !it.lowercase().startsWith("przygotowanie") && !it.lowercase().startsWith("oto ") }
                .forEach { result.add(it) }
        }
        return result.ifEmpty { listOf(rawRecipe.trim()) }
    }

    fun parseMealOfflineFallback(dayKey: String, text: String): NutritionLogEntity {
        val (entry, _) = parseMealAndWeightOffline(dayKey, text)
        return entry
    }

    fun parseMealAndWeightOffline(dayKey: String, text: String): Pair<NutritionLogEntity, Int> {
        val segments = text.lowercase(Locale("pl", "PL"))
            .split(Regex("[,;\\n+]+|\\s+oraz\\s+|\\s+i\\s+"))
            .map { it.trim() }.filter { it.isNotEmpty() }

        var kcal = 0; var p = 0; var f = 0; var c = 0; var fib = 0
        var pot = 0; var mag = 0; var sod = 0; var zn = 0f; var se = 0; var vitD = 0; var om3 = 0
        var totalEstimatedGrams = 0

        val gramsRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:g|gr|gram|gramow|gramów|ml)\\b")
        val kgRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:kg|l)\\b")
        val countRegex = Regex("^(\\d+(?:[.,]\\d+)?)|\\b(\\d+(?:[.,]\\d+)?)\\s*(?:szt|kromk|jaj|banan|bułk|bulk|łyżecz|lyzecz|łyżk|lyzk|kost|gałk|galk|miark|opak)")

        val seenSegments = mutableSetOf<String>()
        for (seg in segments) {
            if (listOf("poczekaj", "odpowiem", "gotuję", "gotuje", "za chwilę", "za chwile", "zaraz").any { it in seg } &&
                polishFoodCatalog.none { food -> food.keywords.any { kw -> kw in seg } }) {
                continue
            }

            val matchedFood = polishFoodCatalog.firstOrNull { food -> food.keywords.any { kw -> kw in seg } }
            val explicitGrams: Double? = gramsRegex.find(seg)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
                ?: kgRegex.find(seg)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()?.let { it * 1000.0 }
            val explicitCount: Double? = if (explicitGrams == null) {
                val m = countRegex.find(seg)
                val rawNum = m?.groupValues?.get(1)?.ifEmpty { m.groupValues.getOrNull(2).orEmpty() }
                rawNum?.replace(",", ".")?.toDoubleOrNull()
            } else null

            val customUnitGrams: Double? = when {
                "łyżecz" in seg || "lyzecz" in seg -> 10.0
                "łyżk" in seg || "lyzk" in seg -> 18.0
                "kostk" in seg -> 12.0
                "kromk" in seg -> 35.0
                "gałk" in seg || "galk" in seg -> 50.0
                else -> null
            }

            if (matchedFood != null) {
                val totalGrams = when {
                    explicitGrams != null -> explicitGrams
                    customUnitGrams != null -> (explicitCount ?: 1.0) * customUnitGrams
                    explicitCount != null -> explicitCount * matchedFood.defaultGrams
                    else -> matchedFood.defaultGrams
                }
                val dedupKey = "${matchedFood.keywords.first()}_${totalGrams.roundToInt()}"
                if (!seenSegments.add(dedupKey)) continue

                totalEstimatedGrams += totalGrams.roundToInt()
                val ratio = (totalGrams / 100.0).coerceIn(0.02, 30.0)
                kcal += (matchedFood.kcal * ratio).roundToInt(); p += (matchedFood.prot * ratio).roundToInt()
                f += (matchedFood.fat * ratio).roundToInt(); c += (matchedFood.carbs * ratio).roundToInt()
                fib += (matchedFood.fiber * ratio).roundToInt(); pot += (matchedFood.potMg * ratio).roundToInt()
                mag += (matchedFood.magMg * ratio).roundToInt(); sod += (matchedFood.sodMg * ratio).roundToInt()
                zn += (matchedFood.zincMg * ratio).toFloat(); se += (matchedFood.selMcg * ratio).roundToInt()
                vitD += (matchedFood.vitDIu * ratio).roundToInt(); om3 += (matchedFood.omega3Mg * ratio).roundToInt()
            } else {
                val fallbackGrams = explicitGrams ?: ((explicitCount ?: 1.0) * (customUnitGrams ?: 120.0))
                totalEstimatedGrams += fallbackGrams.roundToInt()
                val ratio = (fallbackGrams / 100.0).coerceIn(0.05, 15.0)
                kcal += (180 * ratio).roundToInt(); p += (10 * ratio).roundToInt()
                f += (7 * ratio).roundToInt(); c += (19 * ratio).roundToInt()
                fib += (2 * ratio).roundToInt(); pot += (220 * ratio).roundToInt()
                mag += (25 * ratio).roundToInt(); sod += (150 * ratio).roundToInt()
                zn += (1.0 * ratio).toFloat(); se += (8 * ratio).roundToInt()
            }
        }

        val entry = NutritionLogEntity(
            dayKey = dayKey, timestampMs = System.currentTimeMillis(), mealDescription = text.trim(),
            calories = kcal, proteinG = p, fatG = f, carbsG = c, fiberG = fib,
            potassiumMg = pot, magnesiumMg = mag, sodiumMg = sod, zincMg = zn,
            seleniumMcg = se, vitaminDIu = vitD, omega3Mg = om3, needsAiSync = true,
            estimateSource = EstimateSource.OFFLINE, estimateConfirmed = false
        )
        return entry to totalEstimatedGrams.coerceAtLeast(100)
    }

    /**
     * Propozycja offline WYŁĄCZNIE z kalorii i makro (białko decyduje o wariancie). Mikroelementy nie są tu ani celem, ani warunkiem —
     * funkcja nie przyjmuje żadnych wartości mikro. Opcjonalną miękką podpowiedź ([hint], z [com.bioos.domain.micro.MicroHints]) dopisujemy na końcu, bez zmiany reszty.
     */
    fun suggestPolishStoreMealOffline(remKcal: Int, remProt: Int, remCarbs: Int, hint: com.bioos.domain.micro.MicroHint? = null): String {
        val base = when {
            remProt >= 35 ->
                "OPCJA 1 (Obiad wytrawny — Bialko):\n" +
                    "• 180g chudej wolowiny lub piersi z indyka/kurczaka (usmazone na 5g oliwy)\n" +
                    "• 250g pieczonych lub gotowanych ziemniakow + 150g brokulow / ogorka kiszonego\n" +
                    "-> ~540 kcal | 44g B | 48g W | 14g T.\n\n" +
                    "OPCJA 2 (Posilek na slodko — Bialko):\n" +
                    "• 150g skyru naturalnego + 100g twarogu + 70g platkow owsianych\n" +
                    "• 1 banan + lyzeczka kakao\n" +
                    "-> ~640 kcal | 44g B | 78g W | 16g T."
            else ->
                "OPCJA 1 (Szybka kolacja — Jajka i Pieczywo Zytnie):\n" +
                    "• Jajecznica z 3 jajek na masle ze szczypiorkiem + 2 kromki chleba zytniego razowego + 200g pomidorow\n" +
                    "-> ~460 kcal | 26g B | 38g W | 21g T.\n\n" +
                    "OPCJA 2 (Szybki serek wiejski z dodatkami):\n" +
                    "• 200g serka wiejskiego + 1 kromka chleba zytniego + pomidor\n" +
                    "-> ~410 kcal | 30g B | 24g W | 20g T."
        }
        return if (hint == null) base else base + "\n\n" + hint.text
    }

    fun buildOfflineFullDayMenu(targetKcal: Int, isVegetarian: Boolean): GeneratedFullDayMenu {
        val scale = (targetKcal / 2650.0).coerceIn(0.75, 1.45)
        fun sc(v: Int) = (v * scale).roundToInt()

        return if (!isVegetarian) {
            GeneratedFullDayMenu(
                isVegetarian = false,
                meals = listOf(
                    GeneratedDayMeal("Sniadanie", "Jajecznica krolewska na masle z chlebem zytnim i pomidorami", "4 jajka, 10g masla, 2 kromki chleba zytniego (70g), 200g pomidorow malinowych", sc(580), sc(31), sc(28), sc(42), sc(750), sc(65), 4.2f, 65),
                    GeneratedDayMeal("Obiad", "Piers z kurczaka z pieczonymi ziemniakami i brokulami", "200g piersi z kurczaka, 350g ziemniakow, 150g brokulow, 10g oliwy z oliwek", sc(720), sc(54), sc(15), sc(85), sc(2100), sc(145), 3.2f, 45),
                    GeneratedDayMeal("Posilek potreningowy", "Owsianka bialkowa ze skyrem, bananem i pestkami dyni", "80g platkow owsianych, 150g skyru naturalnego, 1 banan (120g), 25g pestek dyni, 10g kakao", sc(740), sc(42), sc(18), sc(98), sc(1150), sc(290), 5.2f, 25),
                    GeneratedDayMeal("Kolacja", "Twarog poltlusty z wedzonym lososiem i pieczywem zytnim", "150g twarogu, 100g lososia wedzonego, 2 kromki chleba zytniego, ogorek kiszony", sc(610), sc(51), sc(18), sc(52), sc(720), sc(85), 3.1f, 45)
                ),
                shoppingList = "4 jajka, 200g piersi z kurczaka, 100g lososia, 150g skyru, 150g twarogu, 350g ziemniakow, 80g platkow owsianych, bochenek chleba zytniego, banan, pomidory, brokul, 25g pestek dyni.",
                estimateSource = EstimateSource.OFFLINE
            )
        } else {
            GeneratedFullDayMenu(
                isVegetarian = true,
                meals = listOf(
                    GeneratedDayMeal("Sniadanie (Wege)", "Owsianka mocy ze skyrem, orzechami brazylijskimi i bananem", "80g platkow owsianych, 150g skyru, 1 banan, 25g pestek dyni, 2 orzechy brazylijskie, 10g kakao", sc(760), sc(40), sc(24), sc(95), sc(1200), sc(310), 5.5f, 80),
                    GeneratedDayMeal("Obiad (Wege)", "Makaron pelnoziarnisty z tofu, ciecierzyca i sosem pomidorowym", "100g makaronu pelnoziarnistego, 180g wedzonego tofu, 100g ciecierzycy, 200g passaty pomidorowej, 10g oliwy", sc(780), sc(44), sc(21), sc(98), sc(1100), sc(165), 4.2f, 25),
                    GeneratedDayMeal("Podwieczorek (Wege)", "Twarog ze szczypiorkiem, awokado i pieczywem zytnim", "200g chudego twarogu, pol awokado (70g), 2 kromki chleba zytniego (70g), pomidor", sc(560), sc(45), sc(14), sc(58), sc(920), sc(95), 3.4f, 20),
                    GeneratedDayMeal("Kolacja (Wege)", "Omlet z 3 jajek z mozzarella, szpinakiem i ziemniakami", "3 jajka, 40g sera mozzarella, 100g szpinaku, 200g gotowanych ziemniakow", sc(550), sc(34), sc(23), sc(46), sc(1150), sc(85), 3.8f, 55)
                ),
                shoppingList = "3 jajka, 180g tofu wedzonego, 100g ciecierzycy, 150g skyru, 200g twarogu, 40g mozzarelli, 100g makaronu, 80g platkow owsianych, 200g ziemniakow, chleb zytni, awokado, banan, szpinak, passata, pestki dyni, 2 orzechy brazylijskie.",
                estimateSource = EstimateSource.OFFLINE
            )
        }
    }
}
