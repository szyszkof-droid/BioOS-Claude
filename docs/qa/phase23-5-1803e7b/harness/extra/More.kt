package qa.cooking
import com.bioos.domain.dishes.*
import com.bioos.domain.cooking.*
import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.ingredients.*
import com.bioos.domain.products.*
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
import kotlinx.coroutines.runBlocking
import java.io.File

private fun foreign(i: String, a: String, b: String) {
    val raw="""{"nazwa":"Symulacja","skladniki":[{"nazwa":"oliwa","tekst":"2 tbsp olive oil"}],"kroki_oryg":["$a"],"kroki":["$b"]}"""
    val recipe=(RecipeParser.parse(raw,foreign=true) as RecipeParse.Ok).recipe
    val fallback=TranslationGuard.checkAgainstSource(listOf(b),a)
    println("$i $a --> $b | guard "+recipe.warnings+" | against source "+fallback+" | final "+recipe.steps)
}
private fun translations(){
    foreign("NI01","Bake at 425°F for 1 hour","Piecz przez 60 minut w 220°C")
    foreign("NI02","Add 1 kg of flour","Dodaj 1 g mąki")
    foreign("NI03","Add 2 L of water","Dodaj 2 ml wody")
    foreign("NI04","Cut into 8 mm slices","Pokrój na plastry o grubości 8 cm")
    foreign("NI05","Store at -18°C","Przechowuj w 18°C")
    foreign("NI06","Bake for an hour","Piecz 60 min i jeszcze 60 min")
    foreign("NI07","Bake for one hour, then rest for one hour","Piecz 60 min")
    foreign("NI08","Use a 10-inch pan","Użyj formy 25 cm")
    foreign("NI09","Add 2 tsp of oil","Dodaj 10 ml oliwy")
    foreign("NI10","Add 2 tsp of oil","Dodaj 10 g oliwy")
    foreign("NI11","Add 1–2 tbsp of oil","Dodaj 1–2 tbsp oliwy")
    foreign("NI12","Add 1–2 lb beef","Dodaj 1–2 lb mięsa")
    foreign("NI13","Preheat to 350–375°F","Rozgrzej do 350–375°F")
    foreign("NI14","Leave for half an hour","Odstaw na 30 minut")
    foreign("NI15","Preheat to 375°F","Rozgrzej do 375 C")
    foreign("NI16","Add 1 kg of flour","Dodaj 1000 g mąki")
    foreign("NI17","Cool for 1 hour and 15 minutes","Chłodź przez 75 minut")
    foreign("NI18","Mix in 1.5 cups of water","Dodaj 375 ml wody")
    foreign("NI19","Freeze at -4°F","Zamroź w -4°F")
    foreign("NI20","Use a 9 inch pan","Użyj formy 23 cm")
    foreign("NI21","Bake at 400°F for 12 minutes","Piecz w 205°C przez 13 minut")
    foreign("NI22","Bake for 25 min","Piecz 25 min, potem dopiecz przez 25 min")
}
private val recipe=RecipeSnapshot("Danie",4,listOf(IngredientRef(1,"Ryż",200.0),IngredientRef(2,"Sól",1.5)),(1..18).map{"Czynność $it"},400.0)
private fun voice(id:String,s:String) {
    val a=CookingVoiceCommands.parse(s)
    val c=CookingController(recipe){0L}
    c.handle(CookingCommand.GoTo(8))
    val r=when(a){
        is CookingVoiceAction.StartTimer->c.handle(CookingCommand.StartTimer(a.minutes))
        is CookingVoiceAction.GoToStep->c.handle(CookingCommand.GoTo(a.step))
        is CookingVoiceAction.CancelTimer-> {
            c.handle(CookingCommand.StartTimer(7.0))
            c.handle(CookingCommand.StartTimer(2.0))
            c.handle(CookingCommand.CancelTimer(c.timers.last().id))
        }
        else->null
    }
    println("$id $s --> $a | $r | step="+(c.stepIndex+1)+" | ms="+c.timers.map{it.durationMs})
}
private fun hint(id:String,s:String){
    val c=CookingController(recipe.copy(steps=listOf("Gotuj przez $s."))){0L}
    val m=c.timerHint()
    val a=CookingVoiceCommands.parse("minutnik na $s")
    val event=m?.let{c.handle(CookingCommand.StartTimer(it))}
    println("$id $s --> voice=$a | hint=$m | $event")
}
private fun cooking(){
    voice("NG01","minutnik na dwadzieścia trzy minuty i czterdzieści pięć sekund")
    voice("NG02","minutnik na godzinę i pół")
    voice("NG03","timer na 2 i pół minuty")
    voice("NG04","timer na godzinę i kwadrans")
    voice("NG05","timer na 10 minut nie jednak 15 minut")
    voice("NG06","minutnik na 12 minut i drugi na 5 minut")
    voice("NG07","timer na 1h30min")
    voice("NG08","timer na 24 godziny")
    voice("NG09","timer na 24 godziny i 1 sekundę")
    voice("NG10","timer na 1:30")
    voice("NG11","minutnik na 1,5")
    voice("NG12","minutnik na 1440")
    voice("NG13","minutnik na -5 minut")
    voice("NG14","krok 100")
    voice("NG15","wróć do poprzedniego kroku")
    voice("NG16","wróć do kroku czternastego")
    voice("NG17","nie anuluj timera")
    voice("NG18","anuluj timer na siedem minut")
    voice("NG19","przejdz do kroku osiemnastego")
    voice("NG20","krok dwudziesty pierwszy")
    hint("NG21","2 min 30 s")
    hint("NG22","1 godz. 15 min")
    hint("NG23","godzinę i 20 minut")
    hint("NG24","12–15 min")
    hint("NG25","pół minuty")
    hint("NG26","dwadzieścia pięć minut")
    hint("NG27","1/2 godziny")
    hint("NG28","1,5 minuty")
    hint("NG29","90 sekund")
    hint("NG30","dwie i pół godziny")
    hint("NG31","1 godz. i 30 min")
    voice("NG32","odlicz kwadrans")
    voice("NG33","ustaw minutnik na zero minut")
    voice("NG34","timer na 25 godzin")
}
private fun posts() {
    val intro="Opowiem o tym, jak przygotowuję takie dania. ".repeat(950)
    val prep="Przygotowanie\nWszystkie składniki dokładnie wymieszaj.\nPodawaj natychmiast po przyrządzeniu."
    val ingredients="Składniki na ciasto:\n2 jajka\n200 g mąki\nSkładniki na sos:\n200 ml mleka\n100 g cukru\n$prep"
    val toc="Spis treści\nSkładniki\nPrzygotowanie\n"
    val more="Przechowywanie\nWstaw przykryte do lodówki na noc.\nTrzymaj w pojemniku maksymalnie trzy dni.\nWartości odżywcze\nJedna porcja dostarcza 215 kcal energii."
    fun page(id:String, body:String, marker:String="Podawaj natychmiast") {
        val html="<article>"+body.lines().joinToString("") { "<p>$it</p>" }+"</article>"
        val s=PageText.extract(html)
        println("$id source="+body.length+" chars="+s.length+" marker="+s.contains(marker)+" ingredients="+RecipeCompleteness.ingredientLines(s)+" stepLines="+RecipeCompleteness.stepLines(s).map{it.take(56)})
    }
    page("NI23","$toc$intro\n$ingredients")
    page("NI24","$toc$intro\nSkładniki – 4 porcje\n2 jajka\n200 g mąki\n$prep")
    page("NI25","$toc$intro\nSkładniki\nJajka – 2 szt.\nMąka – 200 g\n$prep")
    page("NI26","$toc$intro\nSkładniki\nJajka - 2 szt.\nMąka - 200 g\n$prep")
    page("NI27","$ingredients\n$more")
    page("NI28","$ingredients\nWskazówki\n$more")
    page("NI29","$intro\nNewsletter\n$ingredients")
    page("NI30","Ingredients\nDirections\n$intro\nIngredients for the sauce\n1 cup milk\n2 tsp oil\nDirections\nWhisk the milk and oil together for 1 minute.\nServe immediately with your choice of bread.\nTips\nThis dish is perfect for a Sunday lunch.","Serve immediately")
}
private fun pieces()= runBlocking {
    val root=listOf("app/src/main/assets","src/main/assets","snap/app/src/main/assets").map(::File).first{it.exists()}
    val morph=PolishMorphology.fromStreams(File(root,"lexicon_pl.tsv").inputStream(), File(root,"words_pl.txt").inputStream())
    val rec=IngredientRecognizer(morph)
    suspend fun apply(id:String,raw:String,name:String,w:Double?) {
        val p=ProductData(id=14,name=name,nutrients=Nutrients100(120.0,12.0,4.0,9.0),source=ProductSource.OWN,pieceWeightG=w,tbspG=13.5,cupG=150.0)
        val idx=rec.index(listOf(p))
        val sm=StrictIngredientMatcher({idx},null,{it},{_,_->null},{emptyList()})
        val ip=RecipeParser.ingredientOf(name,raw)
        val o=sm.match(ip)
        val v=FormLines.regram(FormLine(null,name,"",qty=ip.qty,source=raw),p)
        println("$id $raw @ $name piece=$w => qty="+ip.qty+" | strict="+o.status+" "+o.grams+" "+o.note+" | form="+v.grams+" warn="+v.warn+" "+v.note)
    }
    apply("NI31","3 plasterki sera żółtego","Ser żółty",500.0)
    apply("NI32","2 kromki chleba żytniego","Chleb żytni",800.0)
    apply("NI33","4 ząbki czosnku","Czosnek",80.0)
    apply("NI34","3 banany","Banan",2000.0)
    apply("NI35","3 banany","Banan",110.0)
    apply("NI36","½ łyżki oliwy","Oliwa",500.0)
    apply("NI37","Mąka – 1½ szkl.","Mąka",1000.0)
    apply("NI38","3 × 125 g jogurtu","Jogurt",125.0)
    apply("NI39","2 puszki pomidorów po 400 g","Pomidory",400.0)
    apply("NI40","2 opakowania twarogu po 250 g","Twaróg",250.0)
    apply("NI41","1½ kromki chleba","Chleb",600.0)
    apply("NI42","2 kromeczki chleba","Chleb",600.0)
    apply("NI43","2 grube plastry szynki","Szynka",300.0)
    apply("NI44","2 cienkie kromki chleba","Chleb",600.0)
    apply("NI45","3 duże ząbki czosnku","Czosnek",50.0)
}
private fun portions() {
    val a=Ingredient(1,"Test A",200.0,Nutrients100(150.0,20.0,5.0,6.0))
    val b=Ingredient(2,"Test B",100.0,Nutrients100(300.0,5.0,0.0,70.0))
    val d=DishCalc.compute(DishDraft("Kolacja",listOf(a,b),360.0,portions=3)) as DishCalculation.Ok
    val m=PortionCalc.storedFrom(d,"Kolacja")
    val e=(PortionCalc.byPortions(m,0.5,null) as PortionResult.Ok).entry
    val f=(PortionCalc.byGrams(m,60.0,null) as PortionResult.Ok).entry
    println("NI46 0.5/3 macro "+e.grams+" g, "+e.kcal+" kcal, "+e.proteinG+" g protein, via grams "+f.kcal+" kcal "+f.proteinG+" g protein")
    println("NI47 3.1/3 and 361/360 "+PortionCalc.byPortions(m,3.1,null)+" "+PortionCalc.byGrams(m,361.0,null))
    val r=recipe.copy(steps=listOf("Ugotuj 200 g ryżu."))
    val c=CookingController(r){0L}
    println("NI48 "+c.handle(CookingCommand.ScalePortions(6))+" "+c.ingredientsSpeech()+" "+c.currentStep)
    val tiny=RecipeScaling.scale(recipe.copy(ingredients=listOf(IngredientRef(1,"Szafran",0.1))),1)
    println("NI49 0.1g/4 --> "+tiny)
    var time=0L
    val t=CookingController(recipe){time}
    t.handle(CookingCommand.StartTimer(1.0))
    t.handle(CookingCommand.GoTo(14))
    time=30_000L
    t.handle(CookingCommand.StartTimer(0.5))
    time=60_000L
    println("NG35 "+t.collectFinished().map{it.stepNumber}+" repeat="+t.collectFinished())
}
fun main(){translations(); posts(); pieces(); portions(); cooking()}
