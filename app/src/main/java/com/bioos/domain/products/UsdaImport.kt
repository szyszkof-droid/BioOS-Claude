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
        r("Cheese, cream", "Serek śmietankowy", "serek kremowy", "serek do smarowania"),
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
        // zboża, mąka, słodycze
        r("Rice, white, long-grain, regular, raw, enriched", "Ryż biały długoziarnisty, surowy", "ryż", "ryż biały"),
        r("Rice, white, long-grain, regular, enriched, cooked", "Ryż biały, ugotowany", "ryż ugotowany"),
        r("Cereals, oats, regular and quick, not fortified, dry", "Płatki owsiane, suche", "płatki owsiane", "owsianka"),
        r("Pasta, dry, enriched", "Makaron suchy", "makaron"),
        r("Buckwheat groats, roasted, dry", "Kasza gryczana prażona, sucha", "kasza gryczana", "gryka"),
        r("Quinoa, uncooked", "Komosa ryżowa (quinoa), sucha", "quinoa", "komosa ryżowa"),
        r("Wheat flour, white, all-purpose, enriched, bleached", "Mąka pszenna", "mąka"),
        r("Sugars, granulated", "Cukier", "cukier biały"),
        r("Honey", "Miód", "miód pszczeli"),
        r("Salt, table", "Sól kuchenna", "sól"),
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
object FdcImporter {
    private const val KCAL = "1008"; private const val KJ = "1062"; private const val PROTEIN = "1003"; private const val FAT = "1004"
    private const val CARBS = "1005"; private const val FIBER = "1079"; private const val SODIUM = "1093"; private const val POTASSIUM = "1092"
    private const val MAGNESIUM = "1090"; private const val ZINC = "1095"; private const val SELENIUM = "1103"; private const val VITD_IU = "1110"
    // mikro spoza kolumn produktu (trafiają do `product_micro` jako źródło USDA): wapń, żelazo, fosfor, wit. C, wit. E (alfa-tokoferol), foliany (suma), B12
    private val EXTRA = mapOf(
        "1087" to com.bioos.domain.micro.Micro.CALCIUM, "1089" to com.bioos.domain.micro.Micro.IRON, "1091" to com.bioos.domain.micro.Micro.PHOSPHORUS,
        "1162" to com.bioos.domain.micro.Micro.VITAMIN_C, "1109" to com.bioos.domain.micro.Micro.VITAMIN_E, "1177" to com.bioos.domain.micro.Micro.FOLATE,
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
        var ph: List<String>? = null
        for (line in portionLines) {
            if (line.isBlank()) continue
            val f = Csv.parseLine(line)
            if (ph == null) { ph = f; continue }
            val idI = ph.indexOf("fdc_id"); val mI = ph.indexOf("modifier"); val aI = ph.indexOf("amount"); val gI = ph.indexOf("gram_weight")
            if (idI < 0 || mI < 0 || aI < 0 || gI < 0) throw IllegalArgumentException("food_portion.csv nie ma kolumn fdc_id/modifier/amount/gram_weight.")
            val id = f.getOrNull(idI) ?: continue
            val rule = idToRule[id] ?: continue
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
                pieceWeightG = pieceG, pieceWeightDefault = pieceG != null
            )
        }
        val found = idToRule.values.toSet()
        return FdcResult(products.sortedBy { it.name }, rules.filter { it !in found }, incomplete, piecesMissing)
    }
}
