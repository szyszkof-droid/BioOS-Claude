package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.PendingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Dwie kolejne transkrypcje z „Dyktuj składniki”. Testujemy szkic i odpowiedź, bez mikrofonu i sieci. */
class AmountEtap9Test {
    private fun answer(text: String, grams: Double?, product: String = "ryż", checkReply: Boolean = false) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val catalog = Kit.FakeCatalog()
            if (product == "jajka") catalog.setPieceWeight(catalog.products.single { it.name == "Jajka" }.id, 55.0).getOrThrow()
            val llm = FakeLlm()
            val writer = Kit.FakeWriter()
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("offline") }, scope)
            ui.join()
            suspend fun dictate(value: String) {
                ui.dictate(value)
                ui.join()
                assertNull(value, ui.state.value.error)
            }
            dictate(product)
            val before = repo.draft(id).ingredients.single()
            assertEquals(PendingStatus.NEEDS_AMOUNT, ui.state.value.pending.single().status)
            dictate(text)
            val after = repo.draft(id).ingredients.single()
            val reply = ui.state.value.messages.last().text
            assertTrue(llm.calls.isEmpty())
            assertTrue(writer.meals.isEmpty() && writer.dishes.isEmpty())
            assertEquals(before.productId, after.productId)
            if (grams == null) {
                assertEquals(before, after)
                assertEquals(PendingStatus.NEEDS_AMOUNT, ui.state.value.pending.single().status)
            } else {
                assertEquals("$product → $text → $reply", grams, after.grams, 0.000001)
                assertEquals(PendingStatus.RESOLVED, ui.state.value.pending.single().status)
                if (checkReply) {
                    val value = Regex("""(?<![\d.,])(\d+(?:[.,]\d+)?)\s*g(?:ram\p{L}*)?\b""", RegexOption.IGNORE_CASE)
                        .find(reply)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
                    assertEquals("Potwierdzenie musi podawać gramaturę ze szkicu: $reply", grams, value)
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun controlSpokenDeka() = answer("piętnaście dekagramów", 150.0, checkReply = true)
    @Test fun controlSpokenPieces() = answer("cztery sztuki", 220.0, "jajka", checkReply = true)
    @Test fun controlNoMassForPiece() = answer("trzy sztuki", null)
    @Test fun controlUnknownUnit() = answer("40 minut", null)
    @Test fun controlSmallMass() = answer("0,075 g", 0.075, checkReply = true)
    @Test fun controlUnambiguousHalf() = answer("pół grama", 0.5, checkReply = true)

    @Test fun explicitGramsResolve() = answer("40 g", 40.0)
    @Test fun bareNumberKeepsQuestionOpen() = answer("40", null)
    @Test fun spokenGramsResolve() = answer("czterdzieści gramów", 40.0)
    @Test fun spokenHalfKiloResolves() = answer("pół kilograma", 500.0)
    @Test fun piecesUseKnownWeight() = answer("3 sztuki", 165.0, product = "jajka")
    @Test fun replyPreservesTenthOfGram() = answer("0,1 g", 0.1, checkReply = true)
    @Test fun replyPreservesHundredths() = answer("0,49 g", 0.49, checkReply = true)
    @Test fun replyPreservesOneAndHalfGrams() = answer("1,5 g", 1.5, checkReply = true)
}
