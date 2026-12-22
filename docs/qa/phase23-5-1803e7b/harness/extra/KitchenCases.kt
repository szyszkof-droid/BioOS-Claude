package qa
import com.bioos.data.dishes.*
import com.bioos.data.kitchen.ProposalView
import com.bioos.domain.ingredients.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.dishes.*
import com.bioos.domain.products.*
import com.bioos.domain.nutrition.*
import java.io.File
import kotlinx.coroutines.runBlocking

fun main()=runBlocking {
 val root=listOf("app/src/main/assets","src/main/assets","snap/app/src/main/assets").map(::File).first{it.exists()}
 fun lines(name:String)=File(root,name+".tsv").readLines().asSequence()
 val morph=PolishMorphology.fromStreams(File(root,"lexicon_pl.tsv").inputStream(),File(root,"words_pl.txt").inputStream())
 val dict=IngredientDict.parse(lines("ingredient_dict"))
 val foods=UsdaAsset.parse(lines("usda_sr_legacy"))
 val refs=RefFoodAsset.parse(lines("matvare_foods"), ProductSource.MATVARE)+RefFoodAsset.parse(lines("ciqual_foods"),ProductSource.CIQUAL)
 val cat=IngredientDict.catalog(foods,dict,refs=refs)
 val typical=TypicalOffAsset.parse(lines("typical_off"))
 val rec=IngredientRecognizer(morph)
 val idx=rec.index(cat,IngredientDict.chooseGroups(dict),null,IngredientDict.defaults(dict),IngredientDict.spiceIds(dict),typical)
 val m=StrictIngredientMatcher({idx},null,{it},{_,_->null},{emptyList()})
 val catalogue=object:ProductCatalog{
  override suspend fun all()=emptyList<ProductData>()
  override suspend fun setPieceWeight(id:Long,grams:Double)=Result.failure<ProductData>(UnsupportedOperationException())
  override suspend fun resolveShared(phrase:String)=m.resolve(phrase)
 }
 println("K = IngredientDictation.parse(allowBareNames=true), D = DietaVoiceMatcher.matchAll(shared matcher, bundled assets)")
 val phrases=listOf(
  "kurczak 200 g ryż 100 g oliwa 15 ml.",
  "kurczak 200 g ryż 100 g oliwa 15 ml i 2 jajka",
  "kurczak 200g ryż 100g oliwa 15ml",
  "kurczak 200 g ryż 100 g 2 jajka",
  "mleko 3,2% 150 ml ryż 75 g",
  "2 jajka kurczak 200 g ryż 100 g",
  "0,25 kg kurczaka i półtorej łyżki oliwy",
  "pół puszki pomidorów",
  "dwie puszki pomidorów",
  "jedna puszka pomidorów 400 g",
  "100 g ryżu jednak 75 g i 2 jajka",
  "100 g ryżu jednak 75 g 2 jajka",
  "200 g kurczaka nie jednak sto pięćdziesiąt gram",
  "200 g kurczaka a nie 150 g",
  "200 g kurczaka nie jednak 150 g.",
  "200 g piersi z kurczaka i banan",
  "200 ml mleka i marchewka",
  "200 g ryżu i gruszka",
  "200 g ryżu i serek wiejski",
  "200 g ryżu i jabłko",
  "200 g sera i szynki",
  "owsianka z bananem i miodem",
  "200 g sera i 20 g szynki",
  "200 g kurczaka i pół banana",
  "2 i pół kromki chleba",
  "dwa i pół jabłka",
  "1½ łyżki oliwy",
  "trzy łyżki płatków owsianych i łyżeczka masła orzechowego",
  "garść migdałów i pół szklanki mleka",
  "połowa kostki masła",
  "jedna główka czosnku i 2 ząbki czosnku",
  "2 ząbki czosnku i 3 plasterki ogórka",
  "dodałem dwieście gramów ryżu i 2 jajka",
  "200g ryżu, poprawka, 175g",
  "150 g jogurtu 0% i dwa kiwi",
  "200 g kurczaka, 100 g ryżu nie jednak 80 g i łyżka oliwy",
  "kurczak 200 g ryż 100 g oliwa 15 ml!",
  "kurczak 200 g ryż 100 g oliwa 15 ml, banan",
  "dwie łyżki oliwy i jeden ząbek czosnku",
  "1 łyżka masła orzechowego i 1 łyżeczka miodu",
  "3 kromki chleba i 2 plasterki sera",
  "1 puszka tuńczyka w sosie własnym",
  "2 plastry ananasa",
  "200 ml mleka 3,2 procent i 2 jajka",
  "200 gram ryżu i 3 jajka",
  "100 g ryżu, nie jednak 150 g, nie jednak 120 g",
  "100 gramów ryżu i 2 jajka, daj przepis",
  "sto gramów ryżu i dwa jajka, daj przepis",
  "mam 200 g kurczaka i 100 g ryżu zaproponuj obiad",
  "hej, zaproponuj obiad z 200 g kurczaka i 100 g ryżu",
  "zaproponuj mi tani obiad z 200 g kurczaka i 100 g ryżu",
  "zaproponuj obiad z dwustu gramów ryżu i dwóch jajek",
  "podwój liczbę porcji",
  "zmniejsz porcje o połowę",
  "zamień 100 g ryżu na 150 g makaronu",
  "zwiększ porcje o 2",
  "usuń cebulę i czosnek",
  "2 jajka i 100 g sera, piecz 20 minut w 180 stopniach",
  "półtora litra mleka",
  "200 g ryżu i jedna puszka kukurydzy",
  "2,5 szklanki mleka i 1,5 łyżeczki kakao",
  "2 plasterki szynki, dwie kromki chleba i ząbek czosnku",
  "kurczak 200 gramów ryż 100 gramów oliwa 15 mililitrów",
  "kurczak 200 g i ryż 100 g i oliwa 15 ml",
  "2 banany i 2 jajka, nie jednak 3 jajka",
  "3 banany, poprawka 2",
  "2 jajka i 150 ml mleka, poprawka 100 ml",
  "półtora banana i dwa jajka",
  "ćwierć kostki masła",
  "1/4 kostki masła",
  "0,5 kostki masła",
  "100 g ryżu i 2 jajka, daj przepis",
  "100 gram ryżu i dwa jajka, daj przepis",
  "1 puszka pomidorów",
  "1 puszka pomidorów 400 g",
  "400 g pomidorów z puszki",
  "4 plasterki pomidora",
  "2 główki czosnku",
  "1 główka czosnku",
  "2 gruszki i 150 g ryżu",
  "200 g ryżu i jedna gruszka",
  "100 g ryżu, nie jednak sto pięćdziesiąt gramów",
  "100 g ryżu jednak sto pięćdziesiąt gramów",
  "100 g ryżu nie jednak pół kilograma",
  "100 g ryżu nie jednak 0,15 kg",
  "100 g ryżu, poprawka na 75 g",
  "2 jajka i 200 g ryżu nie jednak 150 gramów",
  "1 ogórek",
  "2 plastry ogórka",
  "2 ogórki",
  "2 plastry pomidora",
  "1 plaster ogórka",
  "cześć, zaproponuj obiad z 200 g ryżu i 100 g kurczaka",
  "proszę, zaproponuj obiad z 200 g ryżu i 100 g kurczaka",
  "proszę zaproponuj obiad z 200 g ryżu i 100 g kurczaka",
  "2 kromki chleba i 2 plasterki sera, daj przepis"
 )
 phrases.forEachIndexed{i,t->
  val parsed=IngredientDictation.parse(t,true)
  val items=DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(t),catalogue)
  println("T"+(i+1)+" "+t)
  if (i>=46) {
    val strict=IngredientDictation.parse(t)
    val d=SpeechEdits.parse(t)==null && strict.unrecognized.isEmpty() && (strict.ingredients.isNotEmpty() || strict.previousCorrection!=null)
    println(" route strictDictation=$d localInput="+IngredientDictation.withoutRecipeRequest(t))
  }
  println(" K "+parsed.ingredients.joinToString(" | "){"${it.product}:${it.quantity.grams?.let{"${it}g"}?:it.quantity.measure?:it.quantity.pieces?.let{"${it}szt"}?:"?"}"}+" ?${parsed.unrecognized} edit=${SpeechEdits.parse(t)} proposal=${RecipeIntent.detect(t)}")
  println(" D "+items.joinToString(" | "){"${it.rawText}=>${it.product?.name?:("-"+it.localCandidates.size)}:${it.gramsText}"})
 }
 println("M = products with explicitly configured piece weight (g)")
 for((t,b) in listOf(
  "2 plastry ananasa" to ("Ananas" to 1500.0),
  "2 plasterki ogórka" to ("Ogórek" to 270.0),
  "2 plastry szynki" to ("Szynka" to 300.0),
  "1 puszka pomidorów" to ("Pomidory świeże bez konserwantów" to 120.0),
  "1 puszka pomidorów" to ("Pomidor" to 120.0),
  "1 puszka pomidorów" to ("Pomidory w puszce" to 400.0),
  "2 banany" to ("Banan" to 2000.0),
  "2 banany" to ("Banan" to 2.0),
  "pół kostki twarogu" to ("Twaróg" to 250.0),
  "1 kostka masła migdałowego" to ("Masło migdałowe" to 330.0),
  "1 kostka masła orzechowego" to ("Masło orzechowe" to 330.0),
  "2 ząbki czosnku" to ("Czosnek" to 80.0),
  "garść pistacji" to ("Pistacje" to 150.0),
  "garść szpinaku" to ("Szpinak" to 300.0),
  "1 łyżka mąki" to ("Mąka" to 1000.0),
  "2 plasterki pomidora" to ("Pomidor" to 180.0)
 )){
  val p=ProductData(id=14,name=b.first,nutrients=Nutrients100(120.0,12.0,4.0,9.0),source=ProductSource.OWN,pieceWeightG=b.second)
  println("M $t ${b.first} ${b.second}g => ${MeasureResolver.resolve(t,p,b.first)} D=${DietaVoiceMatcher.resolveGramsText(t,"",p)} flagged=${AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(p)}")
 }
 for(name in listOf("kurkuma","liść laurowy","liść sałaty","koper włoski","pieprz ziołowy","pieprzyca","pieprznik jadalny","curry z ciecierzycy","czosnek granulowany","papryka czerwona","papryka słodka mielona","czosnek","liście szpinaku","gałka lodów")){
  val p=ProposalIngredient(name,null,null)
  val recipe=RecipeProposal("Test",2,12,listOf(ProposalIngredient("ryż",100.0,"g"),p),listOf("Gotuj."),emptyList())
  val lines=RecipeImportService(null,m).draftFrom(RecipeProposalChecks.toParsed(recipe),"Test").lines
  val view=ProposalView(recipe,lines,null)
  println("S $name => ${Seasonings.isSeasoning(name)} ${p.line()} ${lines.map{it.status to it.grams}} allReady=${view.allReady} omitted=${view.skippedSeasonings}")
 }
 println("Permutation test: parseVoiceItems rows of concatenated utterance vs single-ingredient rows")
 var total=0; var passed=0
 for(separator in listOf(" ",", "," i "))for(end in listOf("",".","!","?")){
  var n=0; var ok=0
  for(space in listOf(" ","")){
   val items=listOf("kurczak 200${space}g","ryż 100${space}g","oliwa 15${space}ml")
   for(a in items)for(b in items-a)for(c in items-a-b){
    val order=listOf(a,b,c)
    val utterance=order.joinToString(separator)+end
    val expected=order.flatMap{DietaVoiceMatcher.parseVoiceItems(it)}.map{it.rawText}
    val actual=DietaVoiceMatcher.parseVoiceItems(utterance).map{it.rawText}
    n++
    if(expected==actual) ok++ else if(n==1) println("EXAMPLE $utterance -> $actual expected $expected")
   }
  }
  println("PERM separator='$separator' end='$end' $ok/$n")
  total+=n; passed+=ok
 }
 println("PERM total=$total passed=$passed failed=${total-passed}")
 for(id in listOf(168409L,170051L)) {
   val f=foods.first{it.fdcId == id}
   println("USDA $id ${f.description} ${f.portions} pieceWeight=${UsdaProductBuilder.pieceWeight(f)}")
 }
}
