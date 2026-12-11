package com.bioos.domain.products

import kotlin.math.roundToInt

/** Minimalny parser CSV (cudzysłowy, przecinki i podwójne cudzysłowy w polach) — pliki USDA FoodData Central. */
object Csv {
    fun parseLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> { out += sb.toString(); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}

/**
 * Reguła tłumaczenia nazwy: [description] to DOKŁADNY opis produktu w pliku USDA (angielski), [name] i [aliases] to polskie nazwy do wyszukiwania.
 * To jest tylko słownik nazw — żadnych liczb. Wartości odżywcze zawsze pochodzą z pobranego pliku USDA.
 */
data class UsdaRule(val description: String, val name: String, val aliases: List<String> = emptyList(), val piece: String? = null)

/**
 * Słownik polsko-angielski dla importu z USDA FoodData Central (SR Legacy). Importujemy WYŁĄCZNIE produkty z tej listy; reguła, której opisu
 * nie ma w pobranym pliku, jest zgłaszana w wyniku importu jako nieznaleziona (nic nie jest zastępowane „z pamięci”).
 */
object UsdaNameMap {
    private fun r(d: String, n: String, vararg a: String) = UsdaRule(d, n, a.toList())
    /** Z wagą jednej sztuki: [piece] to początek opisu porcji w pliku food_portion.csv (kolumna `modifier`), np. „large”, „medium”. */
    private fun p(d: String, n: String, piece: String, vararg a: String) = UsdaRule(d, n, a.toList(), piece)

    val rules: List<UsdaRule> = listOf(
        // jaja i nabiał
        p("Egg, whole, raw, fresh", "Jajko kurze, całe, surowe", "large", "jajko", "jajka", "jaja"),
        p("Egg, white, raw, fresh", "Białko jaja, surowe", "large", "białko jajka", "białko jajka kurzego"),
        p("Egg, yolk, raw, fresh", "Żółtko jaja, surowe", "large", "żółtko jajka"),
        r("Cheese, cottage, lowfat, 2% milkfat", "Serek wiejski 2% tłuszczu", "serek wiejski", "cottage", "serek cottage"),
        r("Cheese, cottage, nonfat, uncreamed, dry, large or small curd", "Serek wiejski odtłuszczony", "serek wiejski chudy", "cottage chudy"),
        r("Butter, salted", "Masło solone", "masło"),
        r("Milk, whole, 3.25% milkfat, without added vitamin A and vitamin D", "Mleko 3,25% tłuszczu", "mleko", "mleko pełne"),
        r("Milk, reduced fat, fluid, 2% milkfat, with added vitamin A and vitamin D", "Mleko 2% tłuszczu", "mleko"),
        r("Yogurt, plain, low fat", "Jogurt naturalny niskotłuszczowy", "jogurt naturalny", "jogurt"),
        r("Yogurt, plain, whole milk", "Jogurt naturalny pełnotłusty", "jogurt naturalny", "jogurt"),
        r("Cheese, mozzarella, whole milk", "Ser mozzarella", "mozzarella"),
        r("Cheese, gouda", "Ser gouda", "gouda"),
        r("Cheese, parmesan, hard", "Ser parmezan", "parmezan"),
        r("Cheese, feta", "Ser feta", "feta"),
        r("Cheese, cream", "Serek śmietankowy", "serek do smarowania"),
        r("Cheese, ricotta, whole milk", "Ricotta", "ser ricotta"),
        r("Cream, fluid, heavy whipping", "Śmietanka kremówka", "kremówka", "śmietanka 36%"),
        // mięso i ryby
        r("Chicken, broilers or fryers, breast, meat and skin, raw", "Pierś z kurczaka ze skórą, surowa", "pierś z kurczaka", "kurczak pierś", "filet z kurczaka"),
        r("Chicken, broilers or fryers, thigh, meat and skin, raw", "Udo z kurczaka ze skórą, surowe", "udko z kurczaka", "udko kurczaka"),
        r("Turkey, all classes, breast, meat and skin, raw", "Pierś z indyka ze skórą, surowa", "pierś z indyka", "indyk pierś"),
        r("Beef, ground, 85% lean meat / 15% fat, raw (Includes foods for USDA's Food Distribution Program)", "Mielona wołowina 85/15, surowa", "mięso mielone wołowe", "wołowina mielona"),
        r("Pork, ground, 84% lean / 16% fat, raw", "Mielona wieprzowina 84/16, surowa", "mięso mielone wieprzowe", "wieprzowina mielona"),
        r("Pork, fresh, loin, whole, separable lean and fat, raw", "Schab wieprzowy, surowy", "schab"),
        p("Ham, sliced, regular (approximately 11% fat)", "Szynka w plastrach", "slice", "szynka"),
        r("Fish, salmon, Atlantic, farmed, raw", "Łosoś atlantycki hodowlany, surowy", "łosoś"),
        r("Fish, tuna, light, canned in water, drained solids (Includes foods for USDA's Food Distribution Program)", "Tuńczyk w wodzie, odsączony", "tuńczyk", "tuńczyk w puszce"),
        // wersje przetworzone cieplnie (opisy sprawdzone w pliku USDA SR Legacy; liczby wyłącznie z pliku)
        p("Egg, whole, cooked, hard-boiled", "Jajko kurze ugotowane na twardo", "large", "jajko ugotowane", "jajko gotowane", "jajko na twardo", "jajka na twardo", "jajka ugotowane", "jajka gotowane", "jajko kurze ugotowane"),
        p("Egg, whole, cooked, fried", "Jajko kurze smażone (sadzone)", "large", "jajko smażone", "jajka smażone", "jajko sadzone", "jajka sadzone"),
        r("Egg, whole, cooked, scrambled", "Jajecznica (jajka smażone na patelni)", "jajecznica"),
        r("Pasta, cooked, enriched, without added salt", "Makaron ugotowany", "makaron gotowany", "makaron ugotowany bez soli"),
        r("Pasta, whole-wheat, cooked (Includes foods for USDA's Food Distribution Program)", "Makaron pełnoziarnisty ugotowany", "makaron razowy ugotowany", "makaron pełnoziarnisty gotowany"),
        r("Potatoes, boiled, cooked without skin, flesh, without salt", "Ziemniaki gotowane (bez skórki)", "ziemniaki gotowane", "ziemniaki ugotowane", "ziemniak gotowany", "ziemniak ugotowany"),
        r("Potatoes, baked, flesh and skin, without salt", "Ziemniaki pieczone (ze skórką)", "ziemniaki pieczone", "ziemniak pieczony"),
        r("Sweet potato, cooked, baked in skin, flesh, without salt", "Batat pieczony", "bataty pieczone", "słodki ziemniak pieczony"),
        r("Chicken, broilers or fryers, breast, meat only, cooked, roasted", "Pierś z kurczaka pieczona (bez skóry)", "pierś z kurczaka pieczona", "kurczak pieczony", "filet z kurczaka pieczony"),
        r("Chicken, broilers or fryers, breast, meat only, cooked, stewed", "Pierś z kurczaka gotowana (bez skóry)", "pierś z kurczaka gotowana", "pierś z kurczaka ugotowana", "kurczak gotowany", "filet z kurczaka gotowany"),
        r("Chicken, broilers or fryers, breast, meat only, cooked, fried", "Pierś z kurczaka smażona (bez skóry)", "pierś z kurczaka smażona", "kurczak smażony", "filet z kurczaka smażony"),
        r("Turkey, all classes, breast, meat and skin, cooked, roasted", "Pierś z indyka pieczona (ze skórą)", "pierś z indyka pieczona", "indyk pieczony"),
        r("Beef, ground, 85% lean meat / 15% fat, patty, cooked, pan-broiled", "Mielona wołowina 85/15, smażona", "mięso mielone wołowe smażone", "wołowina mielona smażona"),
        r("Pork, ground, 84% lean / 16% fat, cooked, pan-broiled", "Mielona wieprzowina 84/16, smażona", "mięso mielone wieprzowe smażone", "wieprzowina mielona smażona"),
        r("Fish, salmon, Atlantic, farmed, cooked, dry heat", "Łosoś atlantycki hodowlany, pieczony", "łosoś pieczony", "łosoś gotowany", "łosoś ugotowany"),
        r("Buckwheat groats, roasted, cooked", "Kasza gryczana ugotowana", "kasza gryczana gotowana", "kasza gryczana ugotowana", "gryka ugotowana"),
        r("Cereals, oats, regular and quick, unenriched, cooked with water (includes boiling and microwaving), without salt", "Płatki owsiane ugotowane na wodzie", "płatki owsiane gotowane", "płatki owsiane ugotowane", "owsianka na wodzie"),
        r("Quinoa, cooked", "Komosa ryżowa (quinoa) ugotowana", "quinoa ugotowana", "quinoa gotowana", "komosa ryżowa ugotowana"),
        r("Rice, brown, long-grain, cooked (Includes foods for USDA's Food Distribution Program)", "Ryż brązowy ugotowany", "ryż brązowy gotowany", "ryż brązowy ugotowany"),
        r("Bulgur, cooked", "Kasza bulgur ugotowana", "bulgur ugotowany", "bulgur gotowany"),
        r("Couscous, cooked", "Kuskus ugotowany", "kuskus gotowany", "kasza kuskus ugotowana"),
        r("Millet, cooked", "Kasza jaglana ugotowana", "kasza jaglana gotowana", "jaglanka ugotowana"),
        r("Barley, pearled, cooked", "Kasza jęczmienna perłowa ugotowana", "kasza jęczmienna ugotowana", "kasza pęczak ugotowana", "pęczak ugotowany"),
        r("Lentils, mature seeds, cooked, boiled, without salt", "Soczewica ugotowana", "soczewica gotowana", "soczewica ugotowana bez soli"),
        r("Chickpeas (garbanzo beans, bengal gram), mature seeds, cooked, boiled, without salt", "Ciecierzyca ugotowana", "ciecierzyca gotowana", "cieciorka ugotowana"),
        r("Beans, white, mature seeds, cooked, boiled, without salt", "Fasola biała ugotowana", "fasola biała gotowana", "fasola ugotowana"),
        r("Beans, kidney, all types, mature seeds, cooked, boiled, without salt", "Fasola czerwona ugotowana", "fasola czerwona gotowana", "fasola kidney ugotowana"),
        r("Broccoli, cooked, boiled, drained, without salt", "Brokuły gotowane", "brokuł gotowany", "brokuły ugotowane", "brokuł ugotowany"),
        r("Cauliflower, cooked, boiled, drained, without salt", "Kalafior gotowany", "kalafior ugotowany"),
        r("Carrots, cooked, boiled, drained, without salt", "Marchew gotowana", "marchewka gotowana", "marchew ugotowana"),
        r("Spinach, cooked, boiled, drained, without salt", "Szpinak gotowany", "szpinak ugotowany"),
        r("Beverages, water, tap, drinking", "Woda", "woda pitna", "woda z kranu", "woda niegazowana"),

        // zboża, mąka, słodycze
        r("Rice, white, long-grain, regular, raw, enriched", "Ryż biały długoziarnisty, surowy", "ryż", "ryż biały"),
        r("Rice, white, long-grain, regular, enriched, cooked", "Ryż biały, ugotowany", "ryż ugotowany"),
        r("Cereals, oats, regular and quick, not fortified, dry", "Płatki owsiane, suche", "płatki owsiane", "owsianka"),
        r("Pasta, dry, enriched", "Makaron suchy", "makaron"),
        r("Buckwheat groats, roasted, dry", "Kasza gryczana prażona, sucha", "kasza gryczana", "gryka"),
        r("Seeds, sesame seeds, whole, dried", "Nasiona sezamu, suche", "sezam", "nasiona sezamu", "sezam niełuskany"),
        r("Leavening agents, baking powder, double-acting, straight phosphate", "Proszek do pieczenia", "proszek do pieczenia"),
        r("Quinoa, uncooked", "Komosa ryżowa (quinoa), sucha", "quinoa", "komosa ryżowa"),
        r("Wheat flour, white, all-purpose, enriched, bleached", "Mąka pszenna", "mąka"),
        r("Sugars, granulated", "Cukier", "cukier biały"),
        r("Honey", "Miód", "miód pszczeli"),
        r("Salt, table", "Sól kuchenna", "sól", "soli"),
        p("Bread, whole-wheat, commercially prepared", "Chleb pełnoziarnisty", "slice", "chleb razowy", "chleb graham"),
        p("Bread, rye", "Chleb żytni", "slice, regular", "chleb"),
        // owoce i warzywa
        p("Bananas, raw", "Banan, surowy", "medium", "banan", "banany"),
        p("Apples, raw, with skin (Includes foods for USDA's Food Distribution Program)", "Jabłko ze skórką, surowe", "medium", "jabłko", "jabłka"),
        p("Oranges, raw, all commercial varieties", "Pomarańcza, surowa", "fruit", "pomarańcza", "pomarańcze"),
        r("Strawberries, raw", "Truskawki, surowe", "truskawki", "truskawka"),
        r("Blueberries, raw", "Borówki amerykańskie, surowe", "borówki", "jagody"),
        p("Potatoes, flesh and skin, raw", "Ziemniaki ze skórką, surowe", "Potato medium", "ziemniaki", "ziemniak"),
        p("Tomatoes, red, ripe, raw, year round average", "Pomidor, surowy", "medium whole", "pomidor", "pomidory"),
        p("Cucumber, with peel, raw", "Ogórek ze skórką, surowy", "cucumber", "ogórek", "ogórki"),
        p("Onions, raw", "Cebula, surowa", "medium", "cebula"),
        p("Carrots, raw", "Marchew, surowa", "medium", "marchew", "marchewka"),
        r("Broccoli, raw", "Brokuł, surowy", "brokuł", "brokuły"),
        r("Spinach, raw", "Szpinak, surowy", "szpinak"),
        p("Peppers, sweet, red, raw", "Papryka czerwona, surowa", "medium", "papryka"),
        p("Mushrooms, white, raw", "Pieczarki, surowe", "medium", "pieczarki", "pieczarka"),
        p("Garlic, raw", "Czosnek, surowy", "clove", "czosnek"),
        r("Cabbage, raw", "Kapusta, surowa", "kapusta"),
        // tłuszcze, nasiona, strączkowe
        r("Oil, olive, salad or cooking", "Oliwa z oliwek", "oliwa", "olej oliwkowy"),
        r("Oil, canola", "Olej rzepakowy", "olej"),
        r("Oil, coconut", "Olej kokosowy", "kokosowy"),
        r("Peanut butter, smooth style, with salt (Includes foods for USDA's Food Distribution Program)", "Masło orzechowe gładkie", "masło orzechowe", "masło orzechowe gładkie"),
        r("Cocoa, dry powder, unsweetened", "Kakao w proszku, niesłodzone", "kakao"),
        r("Lentils, raw", "Soczewica, sucha", "soczewica"),
        r("Chickpeas (garbanzo beans, bengal gram), mature seeds, raw", "Ciecierzyca, sucha", "ciecierzyca", "cieciorka"),
        r("Beans, white, mature seeds, raw", "Fasola biała, sucha", "fasola"),
        r("Seeds, sunflower seed kernels, dried", "Pestki słonecznika", "słonecznik"),
        r("Seeds, flaxseed", "Siemię lniane", "len"),
        r("Seeds, chia seeds, dried", "Nasiona chia", "chia"),
        r("Nuts, hazelnuts or filberts", "Orzechy laskowe", "orzechy włoskie laskowe", "laskowe"),
        r("Nuts, cashew nuts, raw", "Orzechy nerkowca, surowe", "nerkowce", "orzechy nerkowca"),
        r("Peanuts, all types, raw", "Orzeszki ziemne, surowe", "orzeszki ziemne", "arachidy")
    )
}

/** Wynik budowania produktów z plików FDC: [unmatched] = reguły, których opisu nie ma w pliku; [incomplete] = są w pliku, ale bez kompletnych liczb (nie importujemy). */
data class FdcResult(val products: List<ProductData>, val unmatched: List<UsdaRule>, val incomplete: List<UsdaRule>, val piecesMissing: List<UsdaRule> = emptyList())

/**
 * Import z publicznych plików CSV USDA FoodData Central (`food.csv`, `food_nutrient.csv`). Wartości są na 100 g i pochodzą wyłącznie z plików;
 * brak wartości mikro = null (NIE zero). Produkt bez kompletnych kcal/białka/tłuszczu/węglowodanów nie jest importowany.
 * Identyfikatory składników USDA (numery z `nutrient.csv`): 1008 kcal, 1062 kJ, 1003 białko, 1004 tłuszcz, 1005 węglowodany, 1079 błonnik,
 * 1093 sód, 1092 potas, 1090 magnez, 1095 cynk, 1103 selen, 1110 witamina D (IU). Omega-3 nie jest importowane (w pliku jest rozbite na kwasy).
 */
/** Miary domowe jednego produktu z pliku porcji USDA (gramy na 1 jednostkę). Objętości jednostek to definicje (1 cup = 236,588 ml itd.), nie dane odżywcze. */
internal class Household {
    var cup: Double? = null; var tbsp: Double? = null; var tsp: Double? = null; private var flOz: Double? = null; private var liter: Double? = null
    fun offer(modifier: String, gramsPerUnit: Double) {
        val m = modifier.lowercase()
        when {
            m == "cup" -> cup = cup ?: gramsPerUnit
            m == "tbsp" || m == "tablespoon" -> tbsp = tbsp ?: gramsPerUnit
            m == "tsp" || m == "teaspoon" -> tsp = tsp ?: gramsPerUnit
            m == "fl oz" -> flOz = flOz ?: gramsPerUnit
            m == "liter" -> liter = liter ?: gramsPerUnit
        }
    }
    /** g/ml z pierwszej dostępnej miary (szklanka, łyżka, łyżeczka, fl oz, litr); null gdy plik nie ma żadnej. */
    fun density(): Double? = cup?.let { it / ML_CUP } ?: tbsp?.let { it / ML_TBSP } ?: tsp?.let { it / ML_TSP } ?: flOz?.let { it / ML_FLOZ } ?: liter?.let { it / 1000.0 }
    companion object { const val ML_CUP = 236.588; const val ML_TBSP = 14.7868; const val ML_TSP = 4.92892; const val ML_FLOZ = 29.5735 }
}

object FdcImporter {
    private const val KCAL = "1008"; private const val KJ = "1062"; private const val PROTEIN = "1003"; private const val FAT = "1004"
    private const val CARBS = "1005"; private const val FIBER = "1079"; private const val SODIUM = "1093"; private const val POTASSIUM = "1092"
    private const val MAGNESIUM = "1090"; private const val ZINC = "1095"; private const val SELENIUM = "1103"; private const val VITD_IU = "1110"
    // mikro spoza kolumn produktu (trafiają do `product_micro` jako źródło USDA): wapń, żelazo, fosfor, wit. C, wit. E (alfa-tokoferol — przybliżenie mg α-TE), foliany w DFE (1190), B12.
    // Sprawdzone w nutrient.csv (SR Legacy 2018-04): 1177 = „Folate, total”, 1190 = „Folate, DFE”; dla produktów wzbogacanych kwasem foliowym różnią się mocno (np. ryż biały 231 vs 387 µg), a norma jest w DFE.
    // 1109 = „Vitamin E (alpha-tocopherol)” — w pliku NIE MA wartości w mg α-TE, więc wit. E jest przybliżeniem (zaniżenie możliwe: α-TE obejmuje też inne formy).
    private val EXTRA = mapOf(
        "1087" to com.bioos.domain.micro.Micro.CALCIUM, "1089" to com.bioos.domain.micro.Micro.IRON, "1091" to com.bioos.domain.micro.Micro.PHOSPHORUS,
        "1162" to com.bioos.domain.micro.Micro.VITAMIN_C, "1109" to com.bioos.domain.micro.Micro.VITAMIN_E, "1190" to com.bioos.domain.micro.Micro.FOLATE,
        "1178" to com.bioos.domain.micro.Micro.VITAMIN_B12
    )
    private val wanted = setOf(KCAL, KJ, PROTEIN, FAT, CARBS, FIBER, SODIUM, POTASSIUM, MAGNESIUM, ZINC, SELENIUM, VITD_IU) + EXTRA.keys

    fun build(foodLines: Sequence<String>, nutrientLines: Sequence<String>, rules: List<UsdaRule> = UsdaNameMap.rules, portionLines: Sequence<String> = emptySequence()): FdcResult {
        val byDescription = rules.associateBy { it.description }
        // 1. food.csv: fdc_id → reguła (pierwszy produkt o danym opisie)
        val idToRule = HashMap<String, UsdaRule>()
        var header: List<String>? = null
        for (line in foodLines) {
            if (line.isBlank()) continue
            val f = Csv.parseLine(line)
            if (header == null) { header = f; continue }
            val idI = header.indexOf("fdc_id"); val dI = header.indexOf("description")
            if (idI < 0 || dI < 0) throw IllegalArgumentException("food.csv nie ma kolumn fdc_id/description — to nie jest plik USDA FoodData Central.")
            val rule = byDescription[f.getOrNull(dI)?.trim()] ?: continue
            if (idToRule.values.none { it === rule }) idToRule[f[idI]] = rule
        }
        // 2. food_nutrient.csv: tylko potrzebne składniki dla wybranych produktów
        val values = HashMap<String, HashMap<String, Double>>()
        var nh: List<String>? = null
        for (line in nutrientLines) {
            if (line.isBlank()) continue
            val f = Csv.parseLine(line)
            if (nh == null) { nh = f; continue }
            val idI = nh.indexOf("fdc_id"); val nI = nh.indexOf("nutrient_id"); val aI = nh.indexOf("amount")
            if (idI < 0 || nI < 0 || aI < 0) throw IllegalArgumentException("food_nutrient.csv nie ma kolumn fdc_id/nutrient_id/amount.")
            val nid = f.getOrNull(nI) ?: continue
            if (nid !in wanted) continue
            val id = f.getOrNull(idI) ?: continue
            if (id !in idToRule) continue
            val amount = f.getOrNull(aI)?.toDoubleOrNull() ?: continue
            values.getOrPut(id) { HashMap() }[nid] = amount
        }
        // 3. food_portion.csv (opcjonalny): domyślna waga jednej sztuki (gram_weight / amount) dla reguł z [UsdaRule.piece]
        val pieces = HashMap<String, Double>()
        val household = HashMap<String, Household>()
        var ph: List<String>? = null
        for (line in portionLines) {
            if (line.isBlank()) continue
            val f = Csv.parseLine(line)
            if (ph == null) { ph = f; continue }
            val idI = ph.indexOf("fdc_id"); val mI = ph.indexOf("modifier"); val aI = ph.indexOf("amount"); val gI = ph.indexOf("gram_weight")
            if (idI < 0 || mI < 0 || aI < 0 || gI < 0) throw IllegalArgumentException("food_portion.csv nie ma kolumn fdc_id/modifier/amount/gram_weight.")
            val id = f.getOrNull(idI) ?: continue
            val rule = idToRule[id] ?: continue
            // miary domowe (szklanka, łyżka, łyżeczka) i gęstość — z TEGO SAMEGO pliku porcji, gramy na 1 jednostkę; brak w pliku = NULL
            f.getOrNull(aI)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { amt -> f.getOrNull(gI)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { gr -> household.getOrPut(id) { Household() }.offer(f.getOrNull(mI)?.trim().orEmpty(), gr / amt) } }
            val piece = rule.piece ?: continue
            if (id in pieces) continue
            if (f.getOrNull(mI)?.trim()?.startsWith(piece, ignoreCase = true) != true) continue
            val amount = f.getOrNull(aI)?.toDoubleOrNull()?.takeIf { it > 0 } ?: continue
            val grams = f.getOrNull(gI)?.toDoubleOrNull()?.takeIf { it > 0 } ?: continue
            pieces[id] = grams / amount
        }
        val products = ArrayList<ProductData>()
        val incomplete = ArrayList<UsdaRule>()
        val piecesMissing = ArrayList<UsdaRule>()
        for ((id, rule) in idToRule) {
            val v = values[id].orEmpty()
            val kcal = v[KCAL] ?: v[KJ]?.let { (it / 4.184).roundToInt().toDouble() }
            val protein = v[PROTEIN]; val fat = v[FAT]; val carbs = v[CARBS]
            if (kcal == null || protein == null || fat == null || carbs == null) { incomplete += rule; continue }
            val n = Nutrients100(
                kcal = kcal, proteinG = protein, fatG = fat, carbsG = carbs, fiberG = v[FIBER], sodiumMg = v[SODIUM], potassiumMg = v[POTASSIUM],
                magnesiumMg = v[MAGNESIUM], zincMg = v[ZINC], seleniumMcg = v[SELENIUM], vitaminDIu = v[VITD_IU]
            )
            if (!ProductValidation.check(rule.name, n).ok) { incomplete += rule; continue }
            val pieceG = pieces[id]
            if (rule.piece != null && pieceG == null && portionLines.iterator().hasNext()) piecesMissing += rule
            val extras = EXTRA.mapNotNull { (nid, m) ->
                v[nid]?.takeIf { it >= 0.0 && it <= m.maxPer100g }?.let { m to com.bioos.domain.micro.MicroEntry(it, com.bioos.domain.micro.MicroSource.USDA, com.bioos.domain.micro.MicroConfidence.HIGH) }
            }.toMap()
            products += ProductData(
                micro = extras,
                name = rule.name, brand = null, barcode = null,
                aliases = (rule.aliases + rule.description).distinct(), nutrients = n, source = ProductSource.USDA, confirmed = true,
                pieceWeightG = pieceG, pieceWeightDefault = pieceG != null,
                cupG = household[id]?.cup, tbspG = household[id]?.tbsp, tspG = household[id]?.tsp, densityGPerMl = household[id]?.density()
            )
        }
        val found = idToRule.values.toSet()
        return FdcResult(products.sortedBy { it.name }, rules.filter { it !in found }, incomplete, piecesMissing)
    }
}

/**
 * Skąd pochodzą wartości produktu z bazy startowej: pełny opis pozycji źródłowej USDA (angielski opis z pliku, np. „Egg, whole, cooked, hard-boiled”) i wydanie zbioru.
 * Dzięki temu widać, że „jajko surowe” (143 kcal/100 g), „na twardo” (155) i „jajecznica” (149) to RÓŻNE pozycje źródła. Opis wynika ze słownika importu ([UsdaNameMap]) — bez zgadywania.
 */
object UsdaSourceInfo {
    const val DATASET = "USDA FoodData Central, SR Legacy (wydanie kwiecień 2018)"

    /** Angielski opis pozycji źródłowej albo null (produkt nie jest z USDA albo nie ma wpisu w słowniku). */
    fun description(p: ProductData): String? {
        if (p.source != ProductSource.USDA) return null
        return UsdaNameMap.rules.firstOrNull { it.name == p.name }?.description
            ?: UsdaNameMap.rules.firstOrNull { it.description == p.name }?.description
            ?: p.aliases.firstOrNull { a -> UsdaNameMap.rules.any { it.description == a } }
            ?: p.polishLabel?.takeIf { it.isNotBlank() && it != p.name }?.let { p.name }
            ?: p.aliases.lastOrNull { a ->
                a.contains(',') && a.any { c -> c in 'A'..'Z' } &&
                    UsdaNameMap.rules.none { it.name.equals(a, ignoreCase = true) }
            }
    }

    /** Tekst do pokazania przy produkcie z USDA; null dla innych źródeł. */
    fun text(p: ProductData): String? {
        if (p.source != ProductSource.USDA) return null
        val d = description(p)
        return "Źródło: $DATASET" + (d?.let { " • pozycja źródłowa: „$it”" } ?: "") + " • wartości na 100 g z tej pozycji"
    }
}
