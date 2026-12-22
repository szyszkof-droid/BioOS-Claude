package qa
import com.bioos.data.dishes.*
import com.bioos.data.kitchen.ProposalView
import com.bioos.domain.ingredients.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.dishes.*
import com.bioos.domain.products.*
import com.bioos.domain.nutrition.*
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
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
 println("REF catalog=${cat.size} foods=${foods.size} dict=${dict.size} refs=${refs.size}")
 for(x in listOf("Jajka 2 szt.","Mąka pszenna - 1,5 szkl.","Mąka pszenna - 1,5 szklanki","1/2 łyżeczki proszku do pieczenia","1.5 cups milk","12 oz chicken","2 tbsp olive oil","1 lb beef","3 ząbki czosnku","2 plastry szynki","1 kromka chleba żytniego","2 banany","1 puszka pomidorów","1 garść szpinaku","2 łyżki oliwy","200 g piersi z kurczaka","100 g ryżu","2 jajka","szczypta soli","1,5 szklanki ryżu","200 ml mleka 2%")){
   for(ip in RecipeParser.ingredientsOf(x)){
    val o=m.match(ip)
    println("REF $x -> ${ip.name} ${ip.qty.pieceUnit} ${o.status} ${o.product?.name} ${o.grams}g ${o.note?.take(48)}")
   }
 }
 val catalogue=object:ProductCatalog{
  override suspend fun all()=emptyList<ProductData>()
  override suspend fun setPieceWeight(id:Long,grams:Double)=Result.failure<ProductData>(UnsupportedOperationException())
  override suspend fun resolveShared(phrase:String)=m.resolve(phrase)
 }
 for(t in listOf("banan dwa jajka","2 banany","dwieście pięćdziesiąt gramów kurczaka i dwie kromki chleba","3 plastry szynki i 200 ml mleka 2%","2 plastry sera żółtego","200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego","dwa banany dwa jajka i pół kostki twarogu","3 ząbki czosnku","1 puszka pomidorów","100 g ryżu i 2 jajka","dwieście pięćdziesiąt gramów piersi z kurczaka i półtorej szklanki ryżu")){
  val v=DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(t),catalogue)
  println("REFVOICE $t "+v.joinToString(" | "){"${it.rawText}=>${AiMenuIngredients.searchQueryFor(it.rawText)}=>${it.product?.name?:("-"+it.localCandidates.size)}:${it.gramsText}"})
 }
 for((t,b) in listOf("2 plastry szynki" to ("Szynka" to 300.0),"2 kromki chleba" to ("Chleb" to 600.0),"3 ząbki czosnku" to ("Czosnek" to 50.0),"2 banany" to ("Banan" to 2.0),"2 łyżki oliwy" to ("Oliwa" to 700.0))){
  val p=ProductData(id=14,name=b.first,nutrients=Nutrients100(120.0,12.0,4.0,9.0),source=ProductSource.OWN,pieceWeightG=b.second,tbspG=13.5)
  val idx1=rec.index(listOf(p))
  val sm=StrictIngredientMatcher({idx1},null,{it},{_,_->null},{emptyList()})
  val ip=RecipeParser.ingredientOf(b.first,t)
  val o=sm.match(ip)
  val v=FormLines.regram(FormLine(null,b.first,"",qty=ip.qty,source=t),p)
  println("FORM $t ${ip.qty.pieceUnit} strict=${o.grams} form=${v.grams} dieta=${DietaVoiceMatcher.resolveGramsText(t,"",p)}")
 }
 val link=RecipeLinkService(PageFetcher{ FetchResult.Ok("""<html><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Jajka z chlebem","recipeIngredient":["Jajka 2 szt.","1 kromka chleba żytniego"],"recipeInstructions":["Ugotuj jajka.","Pokrój chleb."]}</script></html>""",it)},RecipeImportService(null,m))
 val r=link.fetchAndParse("https://example.org/recipe")
 println("SHORT ${r::class.simpleName} "+(r as? LinkImportResult.Draft)?.draft?.lines?.map{it.parsedName to it.grams})
 val bad=RecipeLinkService(PageFetcher{ FetchResult.Ok("<p>Składniki</p><p>2 jajka</p><p>Ugotuj i podaj z chlebem.</p>",it)},RecipeImportService(null,m))
 println("SHORT raw "+bad.fetchAndParse("https://example.org/recipe"))
 val en=RecipeLinkService(PageFetcher{ FetchResult.Ok("""<script type="application/ld+json">{"@type":"Recipe","name":"Chicken pie","recipeIngredient":["12 oz chicken","2 tbsp olive oil","1.5 cups milk"],"recipeInstructions":["Bake in a 9-inch pan at 350°F for 25 minutes."]}</script>""",it)},RecipeImportService(null,m))
 println("EN "+en.fetchAndParse("https://example.org/recipe"))
}
