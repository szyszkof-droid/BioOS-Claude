package com.bioos.domain.kitchen

import com.bioos.domain.dishes.HouseUnit
import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.dishes.QuantityResolver
import com.bioos.domain.dishes.RecipeQtyParams
import com.bioos.domain.dishes.UnitConv
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData

/** Znane gęstości płynów (g/ml) używane TYLKO gdy produkt nie ma gęstości w danych; zawsze z oznaczeniem założenia. Wartości podane przez użytkownika (zgłoszenie z czatu Kuchni). */
object LiquidDensity {
    data class Hit(val gPerMl: Double, val what: String)

    private val NON_LIQUID_TAGS = listOf(
        "powder", "bean", "chocolate", "candy", "candies", "cookie", "cake", "biscuit",
        "bar", "chip", "dry", "dried", "coconut-milk", "condensed-milk", "ice-cream",
        "cheese", "meat", "fish", "bread", "pasta", "flour"
    )

    // Nazwa potrawy może zawierać składnik w dopełniaczu albo właściciela marki.
    // Sama wzmianka nie przenosi gęstości płynu na produkt stały.
    private val solids = Regex("""(?:ciast|czekolad|baton|platk|musli|cukierk|chleb|bulka|maka|makaron|pasta|przecier|koncentrat|kanapk|salatk|panier|cukier|prosz|ziarn|mielon|rozpuszczaln|torebk|lisc|susz|herbatnik|czips|lodow|lody|chocolate|chips?|cookies?|cakes?|powder|candy|bread|biscuits?|flakes?|dried|oatmeal|dry|cheese|flour|beans?|candies)[a-z]*""")

    private fun solid(name: String) = PolishText.tokens(name).any { solids.matches(it) }

    fun of(vararg names: String): Hit? {
        if (names.any(::solid)) return null
        // Granica w nazwie handlowej także wyznacza początek słowa.
        val t = " " + names.filter { it.isNotBlank() }.joinToString(" ") {
            PolishText.fold(it.replace(Regex("""(?<=\p{Ll})(?=\p{Lu}\p{Ll})"""), " "))
        } + " "
        val words = Regex("""[a-z0-9]+""").findAll(t).map { it.value }.toSet()
        fun has(vararg w: String) = w.any { t.contains(it) }
        fun hasWord(vararg w: String) = w.any { it in words }
        val nonDrinkFood = hasWord("creamery", "snack", "bar")
        fun hasForm(pattern: String) = words.any(Regex(pattern)::matches)
        return when {
            hasWord("cola", "coli", "cole", "colą", "coke") || has("napoj gazowan", "napoje gazowane", "napoju gazowan", "lemoniad", "sprite", "fanta", "pepsi", "carbonated", "red bull") ||
                (!nonDrinkFood && hasWord("energetyk", "monster", "schweppes", "tonic", "tonik")) -> Hit(1.04, "napój gazowany")
            hasWord("mleko", "mleka", "mlekiem", "mleku", "milk") && !has("kokos", "coconut", "migdal", "almond", "skondensowan", "condensed", "w proszku") -> Hit(1.03, "mleko")
            has(" sok ", " soku ", " soki ", "juice") -> Hit(1.05, "sok")
            hasForm("oliw[aye]|olej(?:u|em|e)?|oils?") -> Hit(0.92, "olej")
            hasForm("miod(?:u|em|y)?|honey") -> Hit(1.4, "miód")
            hasForm("syrop(?:u|em|y)?|syrup") -> Hit(1.33, "syrop")
            has("sos sojow", "soy sauce") -> Hit(1.15, "sos sojowy")
            hasForm("jogurt(?:u|em|y)?|yogh?urt") -> Hit(1.04, "jogurt")
            hasForm("kefir(?:u|em|y)?|maslank[aei]|buttermilk") -> Hit(1.03, "kefir/maślanka")
            hasForm("smietan(?:k)?[aye]|cream") && !has("ice cream", "lody", "lodow") -> Hit(1.01, "śmietana")
            hasWord("ocet", "octu", "vinegar") -> Hit(1.01, "ocet")
            hasForm("(?:bulion|rosol|wywar)(?:u|em|y)?|broth|stock") -> Hit(1.0, "bulion")
            hasWord("wino", "wine", "piwo", "piwa", "piwko", "beer") ||
                (!nonDrinkFood && hasWord(
                    "corona", "lager", "pils", "pilsner", "ipa", "apa", "stout", "porter", "radler", "cydr", "cider",
                    "tyskie", "zywiec", "lech", "heineken", "carlsberg", "perla", "okocim", "warka", "zubr", "lomza",
                    "harnas", "kasztelan", "ksiazece", "desperados", "somersby", "izotonik", "oshee", "powerade",
                    "kompot", "napoj", "napoje", "napoju"
                )) -> Hit(1.0, "napój")
            !nonDrinkFood && hasWord("kawa", "kawy", "kawe", "coffee", "herbata", "herbaty", "herbate", "tea") -> Hit(1.0, "napój")
            has(" woda ", " wody ", " woda,", " wode ", " woda.", " water ", "water,") && !has("coconut", "kokos") -> Hit(1.0, "woda")
            else -> null
        }
    }

    /** Gęstość płynu z tagów kategorii Open Food Facts (`en:beers`, `en:beverages`, `en:fruit-juices`…). */
    fun fromCategories(categories: List<String>): Hit? {
        if (categories.isEmpty()) return null
        val tags = categories.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (tags.any { tag -> NON_LIQUID_TAGS.any { bad -> tag.contains(bad) } }) return null
        fun anyTag(vararg exact: String) = tags.any { t -> exact.any { t == it || t.endsWith(":$it") } }
        fun anySuffix(vararg suf: String) = tags.any { t -> suf.any { t.endsWith(it) } }
        return when {
            anyTag("vegetable-oils", "olive-oils", "oils", "cooking-oils") || anySuffix("-oils") -> Hit(0.92, "olej")
            anyTag("honeys") -> Hit(1.4, "miód")
            anyTag("syrups", "maple-syrups") || anySuffix("-syrups") -> Hit(1.33, "syrop")
            anyTag("vinegars") || anySuffix("-vinegars") -> Hit(1.01, "ocet")
            anyTag("broths", "bouillons", "stocks") -> Hit(1.0, "bulion")
            anyTag("fruit-juices", "juices-and-nectars", "juices", "vegetable-juices", "nectars") || anySuffix("-juices", "-nectars") -> Hit(1.05, "sok")
            anyTag("sodas", "colas", "carbonated-drinks", "sweetened-beverages", "energy-drinks", "lemonades", "tonics") -> Hit(1.04, "napój gazowany")
            anyTag("kefirs", "buttermilks", "fermented-milk-drinks") -> Hit(1.03, "kefir/maślanka")
            anyTag("milks", "uht-milks", "pasteurized-milks", "cow-milks", "whole-milks", "semi-skimmed-milks", "skimmed-milks", "dairy-drinks") -> Hit(1.03, "mleko")
            anyTag("beers", "lagers", "pale-lagers", "pilsners", "ales", "ipas", "stouts", "porters", "non-alcoholic-beers", "radlers", "ciders", "wines", "alcoholic-beverages") ||
                anySuffix("-beers", "-lagers", "-wines", "-ciders") -> Hit(1.0, "napój")
            anyTag("waters", "spring-waters", "mineral-waters", "sparkling-waters") || anySuffix("-waters") -> Hit(1.0, "woda")
            anyTag("iced-teas", "iced-coffees", "beverages", "unsweetened-beverages", "non-alcoholic-beverages", "plant-based-beverages") -> Hit(1.0, "napój")
            else -> null
        }
    }

    fun forProduct(product: ProductData, spokenName: String = ""): Hit? {
        val labels = listOfNotNull(product.polishLabel, product.name)
        if (labels.any(::solid)) return null
        return labels.firstNotNullOfOrNull { of(it) } ?: fromCategories(product.categories)
            ?: spokenName.takeIf { it.isNotBlank() && com.bioos.domain.products.ProductSearch.identifies(it, product) }
                ?.let { of(it) }
    }
}

/**
 * Konserwatywne, jawnie oznaczane („!”) założenia wag popularnych produktów codziennych (sztuki, kromki/plastry, łyżki),
 * używane TYLKO wtedy, gdy dany produkt (z bazy / OFF) nie ma własnej wagi sztuki ani gęstości.
 * Celowo pomija mąki, ryże i niejednoznaczne produkty (tam dalej prosimy o gramy).
 */
object AssumedCulinaryMeasures {
    data class WeightHit(val grams: Double, val what: String, val minPlausibleG: Double = 0.0, val standardSize: Boolean = false)

    private fun joined(vararg names: String): String =
        " " + names.filter { it.isNotBlank() }.joinToString(" ") { PolishText.fold(it) } + " "

    private fun hasAny(t: String, vararg keys: String): Boolean = keys.any { t.contains(it) }

    fun pieceWeight(product: ProductData): WeightHit? {
        val t = joined(product.displayName, product.name, product.aliases.joinToString(" "))
        return when {
            hasAny(t, "jajk", "jajo", " egg", "egg,") && !hasAny(t, "makaron", "likier", "ajerkoniak", "sos", "proszk", "majonez", "bialk", "zolt", "przepior", "quail") ->
                WeightHit(55.0, "jajko M (55 g)", minPlausibleG = 20.0, standardSize = true)
            hasAny(t, "banan") && !hasAny(t, "chips", "susz", "lod", "sok", "jogurt", "koktajl", "ciast") ->
                WeightHit(120.0, "średni banan bez skórki", minPlausibleG = 30.0)
            hasAny(t, "pomidor", "tomato") && !hasAny(t, "sos", "zup", "przecier", "koncentrat", "sok", "susz", "ketchup", "passat", "krupnik") ->
                WeightHit(120.0, "średni pomidor", minPlausibleG = 8.0)
            hasAny(t, "ogorek", "ogork", "cucumber") && !hasAny(t, "zup", "salatk") ->
                WeightHit(150.0, "ogórek", minPlausibleG = 15.0)
            hasAny(t, "jablk", "apple") && !hasAny(t, "sok", "mus", "ocet", "szarlotk", "chips", "ciast") ->
                WeightHit(150.0, "średnie jabłko", minPlausibleG = 30.0)
            hasAny(t, "bulka", "bulk", "kajzerk", "grahamk", "bagietk") && !hasAny(t, "tarta", "tartej") ->
                WeightHit(60.0, "bułka", minPlausibleG = 15.0)
            hasAny(t, "cebul", "onion") && !hasAny(t, "szczypior", "prosz", "granul", "praz", "zup", "sos", "chips") ->
                WeightHit(110.0, "średnia cebula", minPlausibleG = 15.0)
            hasAny(t, "marchew", "carrot") && !hasAny(t, "sok", "zup", "ciast", "przecier", "mus") ->
                WeightHit(61.0, "średnia marchew", minPlausibleG = 8.0)
            hasAny(t, "papryk", "bell pepper", "peppers, sweet") && !hasAny(t, "mielon", "slodk", "ostr", "wedzon", "przypraw", "prosz", "sos", "past", "chili") ->
                WeightHit(119.0, "średnia papryka", minPlausibleG = 15.0)
            hasAny(t, "ziemniak", "potato") && !hasAny(t, "chips", "frytk", "skrob", "maka", "puree", "plack", "susz") ->
                WeightHit(170.0, "średni ziemniak", minPlausibleG = 15.0)
            hasAny(t, "gruszk", "pear") && !hasAny(t, "sok", "susz", "kompot", "dżem", "dzem") ->
                WeightHit(178.0, "średnia gruszka", minPlausibleG = 30.0)
            hasAny(t, "pomarancz", "orange") && !hasAny(t, "sok", "skork", "olejek", "aromat", "dżem", "dzem") ->
                WeightHit(131.0, "średnia pomarańcza", minPlausibleG = 30.0)
            hasAny(t, "cytryn", "lemon") && !hasAny(t, "sok", "kwas", "skork", "aromat", "herbat") ->
                WeightHit(84.0, "średnia cytryna", minPlausibleG = 20.0)
            hasAny(t, "awokad", "avocado") && !hasAny(t, "olej", "oil", "past", "guacamole") ->
                WeightHit(150.0, "średnie awokado", minPlausibleG = 30.0)
            else -> null
        }
    }

    /**
     * Sprawdza, czy podana waga 1 sztuki [grams] jest fizycznie nieprawdopodobnie mała dla znanego produktu
     * (np. 2 g dla banana — typowa pomyłka polegająca na wpisaniu liczby sztuk zamiast wagi jednej sztuki).
     */
    fun implausiblePieceWeightError(product: ProductData, grams: Double): String? {
        val hit = pieceWeight(product) ?: return null
        if (hit.minPlausibleG <= 0.0 || grams >= hit.minPlausibleG) return null
        val gText = if (grams == Math.floor(grams)) grams.toLong().toString()
        else "%.1f".format(java.util.Locale("pl", "PL"), grams)
        return "Waga 1 sztuki produktu „${product.displayName}” ($gText g) wygląda na pomyłkę — wpisz wagę jednej sztuki w gramach (np. ok. ${Math.round(hit.grams)} g), nie liczbę sztuk."
    }

    /** True, gdy zapisana przy produkcie waga sztuki jest fizycznie nieprawdopodobnie mała (pomyłkowy zapis). */
    fun isImplausibleStoredPieceWeight(product: ProductData): Boolean {
        val pw = product.pieceWeightG ?: return false
        return implausiblePieceWeightError(product, pw) != null
    }

    fun sliceWeight(product: ProductData, unitWord: String): WeightHit? {
        val u = PolishText.fold(unitWord)
        val t = joined(product.displayName, product.name, product.aliases.joinToString(" "))
        val isKromka = u.startsWith("kromk") || u.startsWith("kromek")
        val isPlaster = u.startsWith("plaster") || u.startsWith("plastr")
        return when {
            hasAny(t, "chleb", "pieczyw", "tost", "bagietk", "razow", "zytni", "graham") ->
                WeightHit(35.0, "kromka pieczywa")
            isPlaster && hasAny(t, "ser ", "sera", "cheddar", "gouda", "mozzarella", "edam", "ementaler", "zolty", "cheese") && !hasAny(t, "serek", "twarog") ->
                WeightHit(20.0, "plaster sera")
            isPlaster && hasAny(t, "szynk", "poledwic", "wedlin", "salami", "kielbas", "boczek", "baleron", "kabanos", "indyk", "kurczak") ->
                WeightHit(15.0, "plaster wędliny")
            isKromka && hasAny(t, "bulka", "bulk") ->
                WeightHit(30.0, "kromka bułki")
            else -> null
        }
    }

    private fun isGarlic(t: String) = hasAny(t, "czosn", "garlic") && !hasAny(t, "granul", "prosz", "powder", "suszon", "niedzwiedz", "sos", "past", "olej", "oil", "chips")

    /** Waga 1 ząbka (nigdy waga całej główki / sztuki z danych produktu). Tylko czosnek; inaczej null (pytanie o gramy). */
    fun cloveWeight(product: ProductData): WeightHit? =
        if (isGarlic(joined(product.displayName, product.name, product.aliases.joinToString(" ")))) WeightHit(5.0, "ząbek czosnku") else null

    /** Waga 1 główki. Tylko czosnek; inaczej null. */
    fun headWeight(product: ProductData): WeightHit? =
        if (isGarlic(joined(product.displayName, product.name, product.aliases.joinToString(" ")))) WeightHit(50.0, "główka czosnku") else null

    /** Garść orzechów, pestek i bakalii (ok. 30 g); dla innych produktów null (pytanie o gramy). */
    fun handfulWeight(product: ProductData): WeightHit? {
        val t = joined(product.displayName, product.name, product.aliases.joinToString(" "))
        return if (hasAny(t, "orzech", "migdal", "nerkow", "pistacj", "pestk", "slonecznik", "rodzynk", "zurawin", "bakali", " nut", "nuts", "almond", "cashew", "seed", "raisin") &&
            !hasAny(t, "maslo", "masla", "krem", "past", "mleko", "milk", "napoj", "drink", "olej", "oil")
        ) WeightHit(30.0, "garść orzechów/bakalii") else null
    }

    /** „Kostka” masła/margaryny (200 g) albo drożdży (100 g); inne opakowania (słoik, opakowanie, saszetka) — null (pytanie o gramy). */
    fun packWeight(product: ProductData, foldedMeasure: String): WeightHit? {
        if (!foldedMeasure.contains("kostk") && !foldedMeasure.contains("kostek")) return null
        val t = joined(product.displayName, product.name, product.aliases.joinToString(" "))
        return when {
            hasAny(t, "maslo", "masla", "margaryn", "butter") && !hasAny(t, "maslank", "orzech", "peanut", "kakao", "shea") -> WeightHit(200.0, "kostka masła")
            hasAny(t, "drozdz", "yeast") -> WeightHit(100.0, "kostka drożdży")
            else -> null
        }
    }

    /** Produkt konserwowy / w puszce (nazwa, aliasy, kategorie OFF) — tylko jego wagę opakowania wolno przyjąć jako „puszkę”. */
    fun isCanned(product: ProductData): Boolean {
        val t = joined(product.displayName, product.name, product.aliases.joinToString(" "), product.categories.joinToString(" "))
        return hasAny(t, "puszk", "puszce", "konserw", "canned", "in tin", "tinned")
    }

    fun spoonWeight(unit: HouseUnit, vararg names: String): WeightHit? {
        if (unit != HouseUnit.TBSP && unit != HouseUnit.TSP) return null
        val t = joined(*names)
        val isTbsp = unit == HouseUnit.TBSP
        return when {
            hasAny(t, "maslo orzechow", "pasta orzechow", "krem orzechow", "tahini", "peanut butter") ->
                WeightHit(if (isTbsp) 20.0 else 7.0, "pasta/masło orzechowe")
            hasAny(t, "maslo", "masla", "margaryn", "smalec", "butter") && !hasAny(t, "maslank", "ciast", "herbatnik") ->
                WeightHit(if (isTbsp) 15.0 else 5.0, "masło/tłuszcz")
            hasAny(t, "majonez", "mayonnaise", "ketchup", "musztard", "dzem", "konfitur", "hummus", "powidl") ->
                WeightHit(if (isTbsp) 15.0 else 5.0, "sos/smarowidło")
            hasAny(t, "cukier", "ksylitol", "erytrytol", "kakao", "platki owsian", "siemie", "chia") && !hasAny(t, "maka", "maki") ->
                WeightHit(if (isTbsp) 10.0 else 4.0, "produkt sypki")
            else -> null
        }
    }
}

sealed class MeasureOutcome {
    data class Grams(val grams: Double, val note: String, val warn: Boolean) : MeasureOutcome()
    data class Unresolved(val question: String) : MeasureOutcome()
}

/** Miara „jak powiedziano” (np. „1 szklanka”, „2 łyżki”, „250 ml”) → gramy: dane produktu (porcje USDA, gęstość) → znane gęstości płynów (z założeniem) → pytanie. */
object MeasureResolver {
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    /** Gramy z miary płynu BEZ produktu (składnik jeszcze nie wybrany/nieznany): tylko gdy nazwa z wypowiedzi ma znaną gęstość; inaczej null. */
    fun gramsWithoutProduct(measure: String, spokenName: String): Double? {
        val lq = QuantityParser.parse(measure)
        lq.grams?.let { return it }
        val ml = lq.ml ?: lq.house?.let { h ->
            val each = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP; HouseUnit.CUP -> UnitConv.CUP_ML }
            each * (lq.houseCount ?: 1.0)
        } ?: return null
        return LiquidDensity.of(spokenName)?.let { ml * it.gPerMl }
    }

    private val SLICE_WORD = Regex("""plast\p{L}*|krom\p{L}*""")

    fun resolve(measure: String, product: ProductData, spokenName: String): MeasureOutcome =
        resolveParsed(QuantityParser.parse(measure), measure, product, spokenName)

    /**
     * Jak [resolve], dla ilości już odczytanej z linii ([lq]); [measure] to tekst linii/miary (słowo jednostki: plaster/kromka, kostka; komunikaty).
     * Wspólne dla Kuchni, dopasowania importu przepisu i formularza przepisu — ta sama reguła dla plastrów, ząbków, puszek itd.
     */
    fun resolveParsed(lq: com.bioos.domain.dishes.LineQuantity, measure: String, product: ProductData, spokenName: String): MeasureOutcome {
        lq.grams?.let { return MeasureOutcome.Grams(it, "z tekstu", false) }
        QuantityResolver.grams(lq, product)?.let { return MeasureOutcome.Grams(it.grams, it.note, it.warn) }
        // plastry / kromki („2 plastry sera”, „kromka chleba”): waga plastra z założeń kulinarnych, a bez niej — waga sztuki z danych produktu
        if (lq.pieceUnit == com.bioos.domain.ingredients.PieceUnit.SLICE) {
            val count = lq.pieces ?: 1.0
            val unitWord = SLICE_WORD.find(PolishText.fold(measure))?.value ?: "plaster"
            AssumedCulinaryMeasures.sliceWeight(product, unitWord)?.let { hit ->
                return MeasureOutcome.Grams(hit.grams * count, "${fmt(count)} × ${hit.what} (${fmt(hit.grams)} g) — założenie !", true)
            }
            product.pieceWeightG?.takeIf { it > 0.0 && !AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }?.let { w ->
                return MeasureOutcome.Grams(w * count, "${fmt(count)} × waga sztuki z danych produktu (${fmt(w)} g) — przyjęto jako plaster !", true)
            }
        }
        // inne konkretne jednostki (ząbek, puszka, garść, główka, kostka, pęczek, liść…): waga TEJ jednostki albo pytanie o gramy —
        // nigdy waga sztuki produktu w zastępstwie (ząbek ≠ główka czosnku, puszka ≠ świeży pomidor)
        val unit = lq.pieceUnit
        if (unit != null && unit != com.bioos.domain.ingredients.PieceUnit.PIECE && unit != com.bioos.domain.ingredients.PieceUnit.SLICE) {
            val count = lq.pieces ?: 1.0
            val target = spokenName.trim().ifEmpty { product.displayName }
            val hit = when (unit) {
                com.bioos.domain.ingredients.PieceUnit.CLOVE -> AssumedCulinaryMeasures.cloveWeight(product)
                com.bioos.domain.ingredients.PieceUnit.HEAD -> AssumedCulinaryMeasures.headWeight(product)
                com.bioos.domain.ingredients.PieceUnit.HANDFUL -> AssumedCulinaryMeasures.handfulWeight(product)
                com.bioos.domain.ingredients.PieceUnit.PACK -> AssumedCulinaryMeasures.packWeight(product, PolishText.fold(measure))
                else -> null
            }
            hit?.let { return MeasureOutcome.Grams(it.grams * count, "${fmt(count)} × ${it.what} (${fmt(it.grams)} g) — założenie !", true) }
            if (unit == com.bioos.domain.ingredients.PieceUnit.CAN) {
                if (AssumedCulinaryMeasures.isCanned(product)) {
                    product.pieceWeightG?.takeIf { it > 0.0 && !AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }?.let { w ->
                        return MeasureOutcome.Grams(w * count, "${fmt(count)} × opakowanie z danych produktu (${fmt(w)} g) — sprawdź masę netto !", true)
                    }
                }
                return MeasureOutcome.Unresolved("Ile waży puszka „$target”? Podaj masę netto (albo po odsączeniu) w gramach.")
            }
            return MeasureOutcome.Unresolved("Nie znam wagi miary „$measure” dla „$target” — podaj gramy.")
        }
        val ml = lq.ml ?: lq.house?.let { h ->
            val each = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP; HouseUnit.CUP -> UnitConv.CUP_ML }
            each * (lq.houseCount ?: 1.0)
        }
        if (ml != null) {
            LiquidDensity.forProduct(product, spokenName)?.let { d ->
                return MeasureOutcome.Grams(ml * d.gPerMl, "${fmt(ml)} ml × ${"%.2f".format(java.util.Locale.US, d.gPerMl)} g/ml (założenie: ${d.what}) !", true)
            }
        }
        lq.house?.let { h ->
            AssumedCulinaryMeasures.spoonWeight(h, product.displayName, product.name, spokenName)?.let { hit ->
                val count = lq.houseCount ?: 1.0
                val g = hit.grams * count
                return MeasureOutcome.Grams(g, "założenie: ${hit.what} (${fmt(hit.grams)} g)", true)
            }
        }
        val target = spokenName.trim().ifEmpty { product.displayName }
        val ask = if (lq.ml != null) {
            if (target.isNotEmpty()) "Nie znam gęstości produktu „$target” do przeliczenia „$measure” na gramy — podaj gramy."
            else "Nie znam gęstości produktu do przeliczenia „$measure” na gramy — podaj gramy."
        } else {
            if (target.isNotEmpty()) "Nie znam wagi miary „$measure” dla „$target” — podaj gramy albo ml."
            else "Nie znam wagi miary „$measure” — podaj gramy albo ml."
        }
        return MeasureOutcome.Unresolved(ask)
    }
}
