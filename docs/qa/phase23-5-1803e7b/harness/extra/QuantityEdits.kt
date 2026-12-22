package com.bioos.data.kitchen
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.*
import kotlinx.coroutines.runBlocking

fun main()=runBlocking {
 val catalog=Kit.FakeCatalog(Kit.catalogProducts())
 val writer=Kit.FakeWriter()
 val diary=Kit.FakeDiary()
 var clock=1000L
 val repo=KitchenRepository(FakeKitchenStore()) { clock++ }
 val brain=KitchenBrain(FakeLlm(),repo,{id->
  val drafts=RepoDraftStore(repo,id)
  KitchenSession(id,DefaultKitchenToolExecutor(catalog,drafts,writer,diary){ emptyList() },drafts,catalog)
 },{emptyList()})
 for(s in listOf("zmniejsz porcje razy 2","zmniejsz porcje x2","zmniejsz porcje o połowę","podziel porcje przez dwa","zwiększ porcje o 2","podwój liczbę porcji","zwiększ porcje ×2","zamień 400 g ryżu na 150 g jajek","zamień ryż na 150 g jajek","100 g ryżu, poprawka na 75 g","100 g ryżu, nie jednak sto pięćdziesiąt gramów","sto gramów ryżu i dwa jajka, daj przepis","200 g ryżu i gruszka","200 g ryżu i jabłko","2 jajka i 200 g ryżu, nie jednak 150 gramów")){
  val id=repo.newConversation()
  val drafts=brain.session(id).drafts
  if(s.split(" ").first() !in listOf("2","100","sto","200")) drafts.save(KitchenDraft("Test",listOf(IngredientRef(2,"Ryż",400.0)),800.0,4))
  println("E $s before=${drafts.load().portions} ${drafts.load().ingredients}")
  val res=brain.dictate(id,s)
  println(" after=${drafts.load().portions} ${drafts.load().ingredients} cooked=${drafts.load().cookedWeightG} message=${res.toString().take(225)}")
 }
}
