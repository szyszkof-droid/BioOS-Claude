package qa
import com.bioos.domain.dishes.*
import com.bioos.domain.cooking.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.*
import com.bioos.domain.nutrition.*
import com.bioos.data.products.ProductPickerController
import kotlinx.coroutines.*

private fun item(id:Int,name:String,vararg alias:String, pw:Double?=null, density:Double?=null)=
 ProductData(id=id.toLong(), name=name, nutrients=Nutrients100(120.0,12.0,4.0,9.0), source=ProductSource.OWN,
 aliases=alias.toList(),pieceWeightG=pw,densityGPerMl=density)
private fun Quantity.out()=grams?.let{"${it}g"}?:measure?:pieces?.let{"${it}szt"}?:"?"
private val products=listOf(
 item(1,"Banan","banany","banana"),item(2,"Jajko","jajka"),item(3,"Chleb żytni","chleb","chleba","chleba żytniego",pw=600.0),
 item(4,"Szynka","szynki",pw=300.0),item(5,"Mleko 2%","mleka 2%","mleko","mleka",density=1.03),
 item(6,"Pierś z kurczaka","kurczak","kurczaka","piersi z kurczaka"),item(7,"Ryż","ryżu"),item(8,"Oliwa","oliwy",density=0.91),
 item(9,"Pomidor","pomidorów"),item(10,"Czosnek","czosnku",pw=50.0),item(11,"Serek wiejski 5%","serek wiejski 5% tłuszczu"),
 item(12,"Ser żółty","sera żółtego"),item(13,"Twaróg","twarogu",pw=250.0),item(14,"Awokado",pw=180.0),
 item(15,"Szpinak","szpinaku"),item(16,"Mleko 3,2%","mleka 3,2%",density=1.03),item(17,"Makaron"),item(18,"Cebula"),
 item(19,"Batonik","batoniki"),item(20,"Wołowina mielona 10%","wołowiny mielonej 10% tłuszczu"))
private val catalogue=object:ProductCatalog{
 override suspend fun all()=products
 override suspend fun setPieceWeight(id:Long,grams:Double)=Result.failure<ProductData>(UnsupportedOperationException())
 override suspend fun usageForDictation()=mapOf(1L to UsageStat(10,100L),4L to UsageStat(1,300L),5L to UsageStat(3,200L))
}
private suspend fun voice(){
 val phrases=listOf(
 "dwieście pięćdziesiąt gramów piersi z kurczaka i półtorej szklanki ryżu",
 "kurczak 200 g ryż 100 g oliwa 15 ml",
 "200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego",
 "dwa banany dwa jajka i pół kostki twarogu",
 "25 dkg wołowiny mielonej 10% tłuszczu, 3 ząbki czosnku, puszka pomidorów, garść szpinaku, sól i pieprz do smaku, piecz 25 minut w 180 stopniach",
 "1 kromka chleba żytniego, pół awokado, szczypta soli",
 "banan dwa jajka","2 banany","dwieście pięćdziesiąt gramów kurczaka i dwie kromki chleba",
 "3 plastry szynki i 200 ml mleka 2%","2 batoniki","2,5 kg ziemniaków","1,5 szklanki mleka","200 g kurczkaa i 100 g ryszu",
 "dwiescie piecdziesiat gramow kurczaka i poltorej szklanki ryzu","200 g ryżu, nie, jednak 150 g",
 "zaproponuj szybki obiad z 200 g kurczaka i 100 g ryżu",
 "wymyśl lekką kolację białkową bez laktozy do 15 minut",
 "100 g ryżu i 2 jajka, daj przepis","zamień ryż na makaron","usuń cebulę","zwiększ porcje ×2",
 "1/2 łyżeczki proszku do pieczenia","2 jajka i 250 ml mleka 3,2%","półtorej godziny","1 puszka pomidorów","3 ząbki czosnku",
 "2 szklanki ryżu","2 kromki chleba i 2 plastry szynki","200 g ryżu i pół banana","zjadłem dwieście gramów ryżu i 2 jajka",
 "półtorej szklanki mleka", "2.5 kg ziemniaków","3 plasterki szynki i banan", "serek wiejski 5% tłuszczu 200 g")
 phrases.forEachIndexed{i,t->
  val parsed=IngredientDictation.parse(t,true)
  val strict=IngredientDictation.parse(t)
  val items=DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(t),catalogue)
  println("K${i+1} [$t] = "+parsed.ingredients.joinToString(" | "){"${it.product}:${it.quantity.out()}"}+" ?${parsed.unrecognized} strict?${strict.unrecognized} edit=${SpeechEdits.parse(t)} proposal=${RecipeIntent.detect(t)}")
  println("F${i+1} "+items.joinToString(" | "){"${it.rawText}=>${it.product?.name?:("-"+it.localCandidates.size)}:${it.gramsText}"})
 }
 for(w in listOf(null,2.0,120.0,2000.0)){
   val b=products.first().copy(pieceWeightG=w)
   println("F36 $w => "+DietaVoiceMatcher.resolveGramsText("2 banany","",b)+" suspicious="+AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(b))
 }
 val picker=ProductPickerController(catalogue,CoroutineScope(Dispatchers.Unconfined))
 picker.open("Dieta");picker.loadRecent()
 println("F37 "+picker.state.value.recentHits.map{it.product.name})
 val pick=picker.matchDictatedProducts("3 plastry szynki i 200 ml mleka 2%")
 println("F38 "+pick.matched.map{it.name}+pick.remainingQueries)
 listOf("Mleko 3,2% tłuszczu i serek wiejski 5% tłuszczu","Wołowina mielona 10% tłuszczu. Porcja ma 500 kcal.").forEach{println("K36 "+NumberGuard.sanitize(it))}
}
private fun recipes(){
 val lines=listOf("Jajka 2 szt.","Mąka pszenna - 1,5 szkl.","1/2 łyżeczki proszku do pieczenia","1.5 cups milk","12 oz chicken","2 tbsp olive oil","1 lb beef","3 ząbki czosnku","2 plastry szynki","1 kromka chleba","2 banany")
 for(x in lines){
  val q=QuantityParser.parse(x)
  println("I $x => ${IngredientLine.nameOf(x)} ${q.grams}g ${q.ml}ml ${q.pieces} ${q.pieceUnit} ${q.houseCount} ${q.house} completeness=${RecipeCompleteness.ingredientLines(x).size}")
 }
 val body="Składniki\nCiasto:\nJajka 2 szt.\nMąka pszenna - 1,5 szkl.\n1/2 łyżeczki proszku do pieczenia\nNadzienie:\n100 g twarogu\nSos:\n150 ml mleka\nPrzygotowanie\nWymieszaj składniki i piecz przez 25 minut.\nPodaj deser z wcześniej przygotowanym sosem.\n"
 val tail="Przechowywanie\nMożesz trzymać przykryte w lodówce do trzech dni.\nWartości odżywcze\nTo jest przykładowa treść bez znaczenia dla kroków."
 for(extra in listOf("Wskazówki\nPrzygotuj wszystkie składniki dzień wcześniej.\n"+tail,tail)){
  for(n in listOf(0,2400,22500,41000)){
    val raw="Tytuł\n"+"wstęp ".repeat(n/6)+"\n"+body+extra
    val txt=PageText.extract("<article>"+raw.lines().joinToString(""){"<p>$it</p>"}+"</article>")
    println("I blog ${raw.length} => ${txt.length} heading=${txt.indexOf("Składniki")} recipeEnd=${"Podaj deser" in txt} tail=${"Przechowywanie" in txt} ingredients=${RecipeCompleteness.ingredientLines(txt).size} steps=${RecipeCompleteness.stepLines(txt)}")
  }
 }
 val pre="Przejdź do przepisu\nSkładniki\nOpinie\n"+"Wstęp ".repeat(6000)+"\n"+body
 println("I duplicate "+PageText.fit(pre).contains("Podaj deser"))
 println("I duplicate HTML "+PageText.extract("<article>"+pre.lines().joinToString(""){"<p>$it</p>"}+"</article>").let{"length="+it.length+" eggs="+("Jajka 2" in it)+" recipeEnd="+("Podaj deser" in it)})
 val translations=listOf("350°F" to "175°C", "9-inch pan" to "forma 23 cm","1.5 cups milk" to "360 ml mleka","12 oz chicken" to "340 g kurczaka","2 tbsp olive oil" to "30 ml oliwy","1 lb beef" to "454 g wołowiny","Bake 25 min at 350°F" to "Piecz 26 min w 175°C","Bake 25 min at 350°F" to "Piecz 25 min w 175°C i jeszcze 7 min","Bake 25 min at 350°F" to "Piecz 25 min w 350°C","350°F" to "180°C","12 oz chicken" to "355 g kurczaka","12 oz chicken" to "370 g kurczaka","Bake 25 min at 350°F" to "Piecz w 175°C","Bake for 25 min" to "Piecz 25 godzin")
 for((a,b) in translations)println("I $a -> $b guard=${TranslationGuard.check(listOf(a),listOf(b)).size} source=${TranslationGuard.checkAgainstSource(listOf(b),a).size} convert=${StepUnits.convert(a)}")
 val a=Ingredient(1,"Test A",200.0,Nutrients100(150.0,20.0,5.0,6.0))
 val b=Ingredient(2,"Test B",100.0,Nutrients100(300.0,5.0,0.0,70.0))
 val d=DishCalc.compute(DishDraft("Kolacja",listOf(a,b),400.0,portions=4)) as DishCalculation.Ok
 val m=PortionCalc.storedFrom(d,"Kolacja")
 val e=(PortionCalc.byPortions(m,2.0,null) as PortionResult.Ok).entry
 println("I macros ${d.totals.macros} 100g=${d.per100g.macros} portion=${d.perPortion?.macros} half=${e.grams}g ${e.kcal}kcal ${e.proteinG}p")
 println("I fallback "+(DishCalc.compute(d.draft.copy(cookedWeightG=null)) as DishCalculation.Ok).let{"${it.weightG}g ${it.weightApproximate} ${it.per100g.macros}"})
}
private fun cooking(){
 val recipe=RecipeSnapshot("Obiad",4,listOf(IngredientRef(1,"Ryż",200.0),IngredientRef(2,"Sól",1.5)),(1..18).map{"Czynność $it"},400.0)
 var time=0L
 val c=CookingController(recipe){time}
 var view=true
 // Odpowiednik sterowania widokiem w CookingModeScreen, bez Compose i dźwięku.
 fun voice(t:String){
  val a=CookingVoiceCommands.parse(t)
  val cmd=when(a){
   CookingVoiceAction.Next->if(view){view=false;null}else CookingCommand.Next
   CookingVoiceAction.Previous->if(view)null else if(c.isFirst){view=true;null}else CookingCommand.Previous
   CookingVoiceAction.Repeat->if(view)null else CookingCommand.Repeat
   CookingVoiceAction.ShowIngredients->{view=true;null}
   CookingVoiceAction.BackToStep->{view=false;null}
   is CookingVoiceAction.GoToStep->{view=false;CookingCommand.GoTo(a.step)}
   is CookingVoiceAction.StartTimer->CookingCommand.StartTimer(a.minutes)
   CookingVoiceAction.CancelTimer->c.timers.lastOrNull()?.let{CookingCommand.CancelTimer(it.id)}
   else->null
  }
  val event=cmd?.let{c.handle(it)}
  println("C $t -> $a step=${c.stepIndex+1} list=$view timers=${c.timers.map{it.stepNumber to it.remainingMs(time)}} speech=${event?.speech}")
 }
 listOf("zacznij","przeczytaj następny krok","powtórz","cofnij krok","krok dwunasty","ustaw timer na 12 minut","krok osiemnasty","wróć do składników","schowaj składniki","pokaż składniki","wróć do kroku","stoper na półtorej godziny","minutnik na pół minuty","anuluj stoper","dalej","krok 19","minutnik na pół minuty").forEach(::voice)
 time+=30000;println("C +30s ${c.collectFinished()} / again ${c.collectFinished()}")
 time=720000;println("C +12m ${c.collectFinished()} left=${c.timers.map{it.remainingMs(time)}}")
 for(t in listOf("timer na dwanaście minut","minutnik na dwadzieścia pięć minut","ustaw timer na 1 godzinę i 30 minut","timer na 30 sekund","ustaw timer 25 godzin","minutnik na 2 minuty 30 sekund","stoper na poltorej godziny","timer na 1,5 godziny","zakończ gotowanie"))println("C $t -> ${CookingVoiceCommands.parse(t)}")
 val r=CookingController(recipe){time}
 println("C reset ${r.stepIndex+1} ${r.timers} scale ${r.handle(CookingCommand.ScalePortions(8))} ${r.ingredients()} original ${recipe.ingredients}")
 val all=CookingController(recipe){time}
 println("C all steps "+(1..18).map{if(it>1)all.handle(CookingCommand.Next);all.stepIndex+1})
}
fun main()=runBlocking{voice();recipes();cooking()}
