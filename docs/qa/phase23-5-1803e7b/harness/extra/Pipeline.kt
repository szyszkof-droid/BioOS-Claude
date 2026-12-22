package qa.cooking

import com.bioos.data.db.*
import com.bioos.data.dishes.*
import com.bioos.data.products.ProductStore
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.dishes.*
import com.bioos.domain.ingredients.*
import com.bioos.domain.products.*
import com.bioos.ui.dishes.RecipeFormState
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking

// Atrapy pamięci wg RecipeServiceTest. Bez Room, Compose i zewnętrznego modelu.
private class DStore : DishStore {
    val rows = linkedMapOf<Long, SavedDishEntity>()
    private val flow = MutableStateFlow<List<SavedDishEntity>>(emptyList())
    private var next = 1L
    override suspend fun getDish(id: Long) = rows[id]
    override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; rows[id] = dish.copy(id = id); flow.value = rows.values.toList(); return id }
    override suspend fun updateDish(dish: SavedDishEntity) { rows[dish.id] = dish; flow.value = rows.values.toList() }
    val inserted=mutableListOf<NutritionLogEntity>()
    override suspend fun insertLog(log: NutritionLogEntity): Long { inserted += log; return inserted.size.toLong() }
    override suspend fun getLog(id: Long): NutritionLogEntity? = null
    override suspend fun deleteLog(id: Long) {}
}

private class RStore : RecipeStore {
    val rows = linkedMapOf<Long, RecipeEntity>()
    private val flow = MutableStateFlow<List<RecipeEntity>>(emptyList())
    private var next = 1L
    private fun push() { flow.value = rows.values.toList() }
    override fun observeAll(): Flow<List<RecipeEntity>> = flow
    override suspend fun get(id: Long) = rows[id]
    override suspend fun insert(e: RecipeEntity): Long { val id = next++; rows[id] = e.copy(id = id); push(); return id }
    override suspend fun update(e: RecipeEntity) { rows[e.id] = e; push() }
    override suspend fun delete(id: Long) { rows.remove(id); push() }
    override suspend fun markOpened(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastOpenedAtMs = ms); push() } }
    override suspend fun markUsed(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastUsedAtMs = ms); push() } }
}

private class Products : ProductStore {
    val rows = linkedMapOf<Long, ProductData>()
    override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
    override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
    override suspend fun get(id: Long) = rows[id]
    override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
    override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
    override suspend fun delete(id: Long) { rows.remove(id) }
}

fun main()=runBlocking {
    val p=ProductData(id=1,name="Twaróg",source=ProductSource.OWN,nutrients=Nutrients100(120.0,18.0,4.0,3.0),pieceWeightG=250.0)
    val products=Products().apply{rows[1L]=p}
    val ds=DStore()
    val d=DishService(ds,products){5000L}
    val r=RecipeService(RStore(),d){5000L}
    val idx=IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(p))
    val matcher=StrictIngredientMatcher({idx},null,{it},{_,_->null},{emptyList()})
    suspend fun parse(id:String,src:String,orig:String,translation:String,ingredient:String): RecipeFormState {
        val raw="""{"nazwa":"Twaróg pieczony","porcje":2,"skladniki":[{"nazwa":"Twaróg","tekst":"$ingredient"}],"kroki_oryg":["$orig"],"kroki":["$translation"]}"""
        val m=KitchenLlm{_,_ -> Result.success(raw)}
        val s=RecipeImportService(m,matcher).structure(src)
        check(s is RecipeImportResult.Draft) {s.toString()}
        val f=RecipeFormState.fromImport(s.draft)
        println("$id sourceLang="+s.draft.recipe.language+" | form grams="+f.lines.map{it.grams}+" | warn="+f.lines.map{it.warn}+" | approved="+f.lines.map{it.approved}+" | warnings="+f.warnings+" | original="+f.original.length+" | steps="+f.steps)
        return f
    }
    val rawEn="Cheese pie\nServes 2\nIngredients\n1 kg cottage cheese\nDirections\n"
    val valid="Add 1 kg of cottage cheese and bake for 25 minutes at 350°F."
    val bad="Dodaj 1 kg twarogu i piecz 25 minut w 350°C."
    val f=parse("NI50",rawEn+valid,valid,bad,"1 kg cottage cheese")
    val id=(r.save(f.toWrite(RecipeStatus.DRAFT)) as RecipeSaveResult.Saved).id
    val re=RecipeFormState.fromRecipe(r.card(id)!!)
    println("NI51 DRAFT --> form approved="+re.lines.map{it.approved}+" | warnings="+re.warnings+" | original="+re.original.length+" | steps="+re.steps+" | skipped="+re.lines.map{it.skipped}+" | quantityOK="+re.lines.map{it.qtyOk}+" | product="+re.lines.map{it.productId}+" | ready="+r.save(re.toWrite(RecipeStatus.READY),id)+" | snapshot="+r.snapshot(id)?.steps)
    parse("NI52",rawEn+valid,valid,bad.replace("350°C","175°C").replace("1 kg","1 g"),"1 kg cottage cheese")
    parse("NI53",rawEn+valid,valid.replace("25 minutes","55 minutes"),"Dodaj 1 kg twarogu i piecz 55 minut w 175°C.","1 kg cottage cheese")
    suspend fun portion(label:String,ing:String) {
        val form=parse(label,"Twaróg na słodko\nSkładniki\n$ing\nPrzygotowanie\nDokładnie wymieszaj i podawaj.","","Dokładnie wymieszaj i podawaj.",ing)
        val ready=form.copy(lines=form.lines.map{it.copy(approved=true)})
        val id=(r.save(ready.toWrite(RecipeStatus.READY)) as RecipeSaveResult.Saved).id
        val z=r.madeDish(id,RecipeYield(count=2)) as SaveDishResult.Saved
        val e=(d.logPortion(z.id,PortionSpec.Portions(1.0),null) as LogMealResult.Logged).entry
        println("$label $ing | 120 kcal per 100g | form approved explicitly | made="+z.calculation.weightG+" | half="+e.grams+"g "+e.kcal+" kcal | logs="+ds.inserted.size)
    }
    portion("NI54","2 opakowania twarogu po 250 g")
    portion("NI55","2 × 250 g twarogu")
    portion("NI56","2 x 250 g twarogu")
    portion("NI57","2 opakowania (250 g) twarogu")
    suspend fun inflect(id:String,label:String,line:String,w:Double,tsp:Double?=null) {
        val x=p.copy(id=2,name=label,pieceWeightG=w,tspG=tsp)
        val index=IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(x))
        val strict=StrictIngredientMatcher({index},null,{it},{_,_->null},{emptyList()})
        val src="Prosty przepis\nSkładniki\n$line\nPrzygotowanie\nPrzygotuj wszystkie składniki."
        val raw="""{"nazwa":"Prosty przepis","porcje":2,"skladniki":[{"nazwa":"$label","tekst":"$line"}],"kroki":["Przygotuj wszystkie składniki."]}"""
        val m=KitchenLlm{_,_ -> Result.success(raw)}
        val s=RecipeImportService(m,strict).structure(src)
        check(s is RecipeImportResult.Draft) {s.toString()}
        val f=RecipeFormState.fromImport(s.draft)
        println("$id $line @ gram per piece $w gram per tsp $tsp | form grams="+f.lines.map{it.grams}+" | notes="+f.lines.map{it.note}+" | approved="+f.lines.map{it.approved}+" | warnings="+f.warnings+" | unit="+f.lines.map{it.qty?.pieceUnit})
    }
    inflect("NI58","Chleb","4 kromki chleba",600.0)
    inflect("NI59","Chleb","5 kromek chleba",600.0)
    inflect("NI60","Oliwa","4 łyżeczki oliwy",500.0,4.5)
    inflect("NI61","Oliwa","5 łyżeczek oliwy",500.0,4.5)
    inflect("NI62","Oliwa","5 łyżek oliwy",500.0,4.5)
    inflect("NI63","Chleb","2 kromeczki chleba",600.0)
}
