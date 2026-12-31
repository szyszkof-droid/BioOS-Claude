package com.bioos.audit

import com.bioos.domain.nutrition.DietSpeechResult
import com.bioos.domain.nutrition.DietaVoiceMatcher
import org.junit.Assert.*
import org.junit.Test

class VoiceChoicesTest {
    private fun review(left: String, right: String) {
        for (order in listOf(listOf(left, right), listOf(right, left))) {
            assertEquals(order.toString(), DietSpeechResult.Review(order), DietSpeechResult.from(order))
        }
    }

    @Test fun differentFatPercentages() {
        review("200 ml mleka 3,2%", "200 ml mleka 2%")
        review("ser 12% 80 g", "ser 18% 80 g")
    }

    @Test fun droppedPortionOrFirstFood() {
        review("150 g ryżu", "ryż")
        review("dwa banany", "banany")
        review("pół awokado i trzy jajka na miękko", "trzy jajka na miękko")
        review("30 g sera i 70 g chleba", "70 g chleba")
    }

    @Test fun negativeMeaningCannotBeLostOrMoved() {
        review("bez stu gramów ryżu", "sto gramów ryżu")
        review("bez 100 g jabłka i 20 g sera", "100 g jabłka i bez 20 g sera")
        review("jogurt bez laktozy 120 g", "jogurt z laktozą 120 g")
        review("nie dodawaj dwóch jajek", "dodawaj dwa jajka")
    }

    @Test fun missingQuantityRemainsUnspecified() {
        for (name in listOf("ryż", "banan", "jabłko")) {
            val row = DietaVoiceMatcher.parseSpeechResult(name).single()
            assertNull(name, row.parsedGrams)
        }
    }
}
