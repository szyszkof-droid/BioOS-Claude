package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.kitchen.*
import com.bioos.data.products.*
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.*
import com.bioos.modules.nutrition.DiaryDeletions
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class JournalIntentRegressionTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private var time=LocalDate.of(2026,1,16).atTime(7,15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val file="intent13-"+UUID.randomUUID()+".db"
    private fun connect()=Room.databaseBuilder(app,BioDatabase::class.java,file).build()
    private lateinit var db:BioDatabase
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private val dao get()=db.bioDao()
    private val productStore get()=RoomProductStore(dao)
    private fun repo()=KitchenRepository(RoomKitchenStore(dao)){time}
    private var requests=0
    private fun session(r:KitchenRepository,id:Long): KitchenToolExecutor {
        val store=productStore
        val products=ProductRepository(store,OffSource{requests++;error("offline")})
        val dishes=DishService(RoomDishStore(db),store){time}
        return KitchenWiring.create(KitchenLlm{_,_->requests++;error("offline")},r,store,products,dishes,dao,{emptyList()}).session(id).executor
    }
    private suspend fun food(name:String,energy:Double)=productStore.insert(ProductData(
        name=name, nutrients=Nutrients100(energy,10.0,2.0,20.0),source=ProductSource.OWN,confirmed=true),time)
    private suspend fun commit(x:KitchenToolExecutor,t:MealType):Long {
        val pending=x.execute(ToolCall.SaveMeal(t,null,null),localOnly=true) as ToolResult.NeedsConfirmation
        return checkNotNull((x.confirm(pending.pending) as ToolResult.Committed).id)
    }
    @Before fun init(){db=connect()}
    @After fun close(){scope.cancel();db.close();app.deleteDatabase(file);assertEquals(0,requests)}
    private fun nextAfterHours(explicitNew:Boolean,otherRoom:Boolean)=runBlocking {
        val breakfast=food("Jajko gotowane",140.0)
        val lunch=food("Ryż suchy",350.0)
        val a=repo()
        val first=a.newConversation()
        a.saveDraft(first,KitchenDraft("Śniadanie",listOf(IngredientRef(breakfast,"Jajko gotowane",100.0))))
        val id=commit(session(a,first),MealType.BREAKFAST)
        val original=checkNotNull(dao.getNutritionLog(id))
        db.close()
        time+=6*3600000L
        db=connect()
        val r=repo()
        val cid=if(otherRoom)r.newConversation() else first
        val x=session(r,cid)
        if(!otherRoom) {
            assertTrue(x.savedMealState()?.matchesDraft==true)
            assertNull(x.savedMealState()?.info?.logId)
        }
        if(explicitNew)assertTrue(x.newDraft() is ToolResult.Ok)
        val response=x.execute(ToolCall.AddIngredient("Ryż suchy",Quantity(grams=80.0),lunch),localOnly=true)
        val current=r.draft(cid)
        assertEquals(original,dao.getNutritionLog(id))
        assertEquals(1,dao.logsWithIngredients().size)
        if(current.ingredients.map{it.productId}!=listOf(lunch)) {
            assertTrue("Śniadanie i obiad połączone bez jasnego wyboru: $current",response is ToolResult.Rejected || response is ToolResult.NeedsConfirmation)
            return@runBlocking
        }
        val l=commit(x,MealType.LUNCH)
        val result=checkNotNull(dao.getNutritionLog(l))
        assertNotEquals(id,l)
        assertEquals(280,result.calories)
        assertEquals(21600000L,result.timestampMs-original.timestampMs)
        assertEquals(2,dao.logsWithIngredients().size)
        assertEquals(original,dao.getNutritionLog(id))
    }
    @Test fun snt03SixHoursSameConversation()=nextAfterHours(false,false)
    @Test fun snt03ExplicitFreshDraft()=nextAfterHours(true,false)
    @Test fun snt03OtherConversation()=nextAfterHours(false,true)

    private suspend fun sample():NutritionLogEntity {
        val a=NutritionLogEntity(dayKey="2026-01-16",timestampMs=time,mealDescription="A",calories=117,proteinG=4,fatG=3,carbsG=18)
        return a.copy(id=dao.insertNutritionLog(a))
    }
    @Test fun visibleReceiptDetectsAnExternalChangeWithoutGrantingFreshUndo() = runBlocking {
        val p = food("Kuskus", 120.0)
        val r = repo()
        val id = r.newConversation()
        r.saveDraft(id, KitchenDraft("Miska", listOf(IngredientRef(p, "Kuskus", 80.0))))
        val x = session(r, id)
        val entry = commit(x, MealType.DINNER)
        val before = requireNotNull(dao.getNutritionLog(entry))
        assertEquals(entry, x.savedMealState()?.info?.logId)
        dao.updateNutritionLog(before.copy(proteinG = before.proteinG + 1))
        for (reader in listOf(x, session(repo(), id))) {
            val state = requireNotNull(reader.savedMealState())
            assertTrue(state.matchesDraft)
            assertTrue(state.info.changedInDiary)
            assertEquals(entry, state.info.entryId)
            assertNull(state.info.logId)
            assertTrue(reader.undoLastMeal() is ToolResult.Rejected)
            assertTrue(reader.execute(ToolCall.SaveMeal(MealType.DINNER, null, null), localOnly = true) is ToolResult.Rejected)
        }
        assertEquals(before.proteinG + 1, dao.getNutritionLog(entry)!!.proteinG)
    }

    @Test fun deletingInDiaryClearsIndicatorWithoutReopeningOldAuthority() = runBlocking {
        val p = food("Kaki", 76.0)
        val r = repo()
        val id = r.newConversation()
        r.saveDraft(id, KitchenDraft("Kaki", listOf(IngredientRef(p, "Kaki", 90.0))))
        val x = session(r, id)
        val entry = commit(x, MealType.SNACK)
        dao.deleteNutritionLog(entry)
        assertNull(x.savedMealState())
        assertTrue(x.undoLastMeal() is ToolResult.Rejected)
        val second = commit(x, MealType.SNACK)
        assertNotEquals(entry, second)
        assertNotNull(dao.getNutritionLog(second))
    }

    @Test fun reissuedConfirmationRejectsPriorButtonEvenForIdenticalContents() = runBlocking {
        val p = food("Czereśnie", 60.0)
        val r = repo()
        val id = r.newConversation()
        r.saveDraft(id, KitchenDraft("Owoce", listOf(IngredientRef(p, "Czereśnie", 65.0))))
        val x = session(r, id)
        suspend fun request() = (x.execute(ToolCall.SaveMeal(MealType.LUNCH, null, null),
            localOnly = true) as ToolResult.NeedsConfirmation).pending
        val old = request()
        x.cancelPending()
        val fresh = request()
        assertTrue(x.confirm(old) is ToolResult.Rejected)
        assertTrue(x.confirm(fresh) is ToolResult.Committed)
    }

    @Test fun snt27StaleDeleteAndStaleRestore()=runBlocking {
        val a=sample()
        val b=a.copy(mealDescription="B",calories=156)
        val c=b.copy(mealDescription="C",carbsG=22)
        val service=DiaryDeletions(db,scope){time}
        dao.updateNutritionLog(b)
        assertFalse(service.delete(a))
        assertEquals(b,dao.getNutritionLog(a.id))
        assertTrue(service.delete(b))
        val token=service.pending.value.single()
        dao.insertNutritionLog(c)
        assertFalse(service.restore(token))
        assertEquals(c,dao.getNutritionLog(a.id))
        assertTrue(service.pending.value.isEmpty())
    }
    @Test fun snt27LateRestoreCannotReinsert()=runBlocking {
        val a=sample()
        val service=DiaryDeletions(db,scope){time}
        assertTrue(service.delete(a))
        val token=service.pending.value.single()
        time=token.expiresAt
        assertFalse(service.restore(token))
        assertNull(dao.getNutritionLog(a.id))
    }
    @Test fun snt27ConcurrentRestoreOnce()=runBlocking {
        val a=sample()
        val b=sample()
        val service=DiaryDeletions(db,scope){time}
        assertTrue(service.delete(a))
        val token=service.pending.value.single()
        val changed=b.copy(mealDescription="po edycji",fatG=5)
        dao.updateNutritionLog(changed)
        val success=List(2){async(Dispatchers.IO){service.restore(token)}}.awaitAll()
        assertEquals(1,success.count{it})
        assertEquals(a,dao.getNutritionLog(a.id))
        assertEquals(changed,dao.getNutritionLog(b.id))
    }

    private suspend fun seed(grams:Double=85.0):Pair<Long,KitchenDraft> {
        val id=repo().newConversation()
        val p=food("Makaron razowy",370.0)
        val d=KitchenDraft("Makaron",listOf(IngredientRef(p,"Makaron razowy",grams)),portions=3)
        repo().saveDraft(id,d)
        return id to d
    }
    private val lunch get()=ToolCall.SaveMeal(MealType.LUNCH,null,null)
    private suspend fun reopen(){db.close();time+=2000;db=connect()}
    private fun resave(action:String)=runBlocking {
        val (id,d)=seed(95.5)
        val n=commit(session(repo(),id),MealType.LUNCH)
        val row=dao.getNutritionLog(n)
        reopen()
        val x=session(repo(),id)
        when(action){
            "same" -> repo().saveDraft(id,d.copy(ingredients=d.ingredients.map { it.copy() }))
            "amount" -> assertTrue(x.execute(ToolCall.ChangeAmount("Makaron razowy", Quantity(grams=95.5)),localOnly=true) is ToolResult.Ok)
            "revert" -> {
                repo().saveDraft(id,d.copy(ingredients=d.ingredients.map{it.copy(grams=90.0)}))
                repo().saveDraft(id,d)
            }
            "clear" -> {
                assertTrue(x.newDraft() is ToolResult.Ok)
                reopen()
                repo().saveDraft(id,d)
            }
            else -> error(action)
        }
        reopen()
        val y=session(repo(),id)
        assertEquals(d,repo().draft(id))
        assertTrue(y.execute(lunch,localOnly=true) is ToolResult.Rejected)
        assertNull(y.savedMealState()?.info?.logId)
        assertTrue(y.undoLastMeal() is ToolResult.Rejected)
        assertEquals(listOf(row),dao.logsWithIngredients())
    }
    @Test fun equalSavePreservesDuplicateProtection()=resave("same")
    @Test fun fractionalNoOpKeepsReceipt()=resave("amount")
    @Test fun revertingAnEditIsNotAnotherMeal()=resave("revert")
    @Test fun undoAfterReopeningDoesNotPermitSavingTwice()=resave("clear")
    @Test fun concurrentConfirmationsForOneDraftCommitOnce()=runBlocking {
        val (id,_)=seed()
        val jobs=List(2){
            val x=session(repo(),id)
            val p=(x.execute(lunch,localOnly=true) as ToolResult.NeedsConfirmation).pending
            suspend { x.confirm(p) }
        }
        val results=jobs.map{ run->async(Dispatchers.IO){run()} }.awaitAll()
        assertEquals(1,results.filterIsInstance<ToolResult.Committed>().size)
        assertEquals(1,results.filterIsInstance<ToolResult.Rejected>().size)
        assertEquals(1,dao.logsWithIngredients().size)
    }
    @Test fun afterDeletionIdenticalDraftMayBeSubmittedOnce()=runBlocking {
        val (id,_)=seed()
        val x=session(repo(),id)
        commit(x,MealType.LUNCH)
        assertTrue(x.undoLastMeal() is ToolResult.Ok)
        reopen()
        val y=session(repo(),id)
        assertNull(y.savedMealState())
        val n=commit(y,MealType.LUNCH)
        assertEquals(n,dao.logsWithIngredients().single().id)
    }
    @Test fun changedAmountMayBeConfirmedButCannotUndoPreviousRow()=runBlocking {
        val (id,d)=seed()
        val prior=commit(session(repo(),id),MealType.LUNCH)
        val original=dao.getNutritionLog(prior)
        reopen()
        val x=session(repo(),id)
        repo().saveDraft(id,d.copy(ingredients=d.ingredients.map{it.copy(grams=40.0)}))
        assertTrue(x.undoLastMeal() is ToolResult.Rejected)
        val second=commit(x,MealType.LUNCH)
        assertEquals(148,dao.getNutritionLog(second)?.calories)
        assertTrue(x.undoLastMeal() is ToolResult.Ok)
        assertEquals(listOf(original),dao.logsWithIngredients())
    }
}
