package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.data.ingredients.MorphologyLoader
import com.bioos.data.kitchen.*
import com.bioos.data.products.*
import com.bioos.domain.ingredients.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class Snt19Catalog131Test {
    @Test fun declinedBeverageWithDistractingBrandsInBothInputOrders() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val off = SqliteCommunityStore(app)
        val rows = linkedMapOf<String, CommunityProduct>()
        GZIPInputStream(File("src/gpt/assets/off-pl.gzip").inputStream()).bufferedReader().useLines { lines ->
            OffPlParser.parse(lines, { rows[it.code] = it })
        }
        off.replaceAll(rows.values.asSequence(), 1234L, {})
        assertTrue(off.count() > 20000)
        val ref = UsdaTestData.catalog()
        val dict = UsdaTestData.dict
        val index = IngredientRecognizer(MorphologyLoader.load(app)).index(
            off.all().map { it.toProductData() } + ref, IngredientDict.chooseGroups(dict),
            null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), UsdaTestData.typical
        )
        for (spoken in listOf("0,5 litra coli", "coli 0,5 l", "0,5 litra cola", "cola 0,5 l")) {
            for (voice in listOf(true, false)) {
                val db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).build()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
                try {
                    val store = RoomProductStore(db.bioDao())
                    val repo = ProductRepository(store, { error("Offline") }, community = off)
                    val resolver = StrictIngredientMatcher({ index }, null, { RoomProductCatalog(store, repo).adopt(it) },
                        { src, name -> store.findByNameSource(name, src) }, { emptyList() })
                    val catalog = RoomProductCatalog(store, repo, community = off, shared = resolver, referenceCatalog = { ref })
                    val diet = DietaVoiceMatcher.matchSpeechResult(spoken, catalog).single()
                    assertTrue(diet.toString(), diet.product?.name?.contains("cola", ignoreCase = true) == true)
                    assertTrue(store.observeAll().first().isEmpty())
                    val chats = KitchenRepository(FakeKitchenStore())
                    val llm = FakeLlm()
                    val id = chats.newConversation()
                    chats.saveDraft(id, KitchenDraft())
                    val brain = KitchenBrain(llm, chats, { n ->
                        val drafts = RepoDraftStore(chats, n)
                        val tools = DefaultKitchenToolExecutor(catalog, drafts, Kit.FakeWriter(), Kit.FakeDiary()) { emptyList() }
                        KitchenSession(n, tools, drafts, catalog)
                    }, { emptyList() }, bgScope = scope)
                    val ui = KitchenChatController(id, brain, chats, { emptyList() }, { LookupResult.Failed("offline") }, scope)
                    ui.join()
                    if (voice) ui.submitDictation(spoken) else ui.send(spoken, askAi = false)
                    ui.join()
                    val entry = chats.draft(id).ingredients.single()
                    assertEquals(spoken, "Cola", entry.name)
                    assertNotNull(entry.productId)
                    assertEquals(520.0, entry.grams, 0.001)
                    assertTrue(ui.state.value.questions.isEmpty())
                    assertEquals(0, llm.calls.size)
                } finally {
                    scope.cancel()
                    db.close()
                }
            }
        }
    }
}
