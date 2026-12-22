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
 for(x in listOf("banan 200 g ryż 100 g oliwa 15 ml", "banan 200 g ryż 100 g oliwa 15 ml.", "banan 200 g, ryż 100 g, oliwa 15 ml.", "banan 200 g ryż 100 g oliwa 15 ml!", "ryż 100 g oliwa 15 ml.", "ryż 100 g oliwa 15 ml", "2 ząbki czosnku i 3 plasterki ogórka", "2 puszki pomidorów")){
   val rows=DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(x),catalogue)
   val db=rows.filter{it.product!=null}
   val result=AiMenuIngredients.sumExactDbItems(rows)
   println("Q $x -> "+rows.joinToString(" | "){"${it.rawText} ${it.product?.name} ${it.parsedGrams}g"}+" allDbReady=${db.size==rows.size && db.isNotEmpty() && db.all{it.parsedGrams!=null}} dbKcal=${result.kcal}")
 }
}
