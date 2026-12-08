package com.bioos.core.ai

import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.validProfile
import com.bioos.domain.readiness.MorningRecord
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** Ekran „Jakie dane idą do AI” nie może twierdzić czegoś innego niż robi kod: lista pól jest porównywana z prawdziwym JSON-em. */
class AiDataCatalogTest {

    /** DAO bez danych: metody zwracające listę (także suspend) dają pustą listę, reszta null. */
    private val emptyDao: BioDao = Proxy.newProxyInstance(BioDao::class.java.classLoader, arrayOf(BioDao::class.java)) { _, m, _ ->
        // metody suspend mają w sygnaturze Continuation i zwracają Object — też dajemy pustą listę (payload czyta tylko listy)
        val isSuspend = m.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation"
        if (isSuspend || List::class.java.isAssignableFrom(m.returnType)) emptyList<Any>() else null
    } as BioDao

    private fun payload(): JSONObject = runBlocking {
        val today = com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis())
        // 4 dni przed dzisiaj — wystarczy na normę HRV (min. 3 dni), więc pole baselineRmssdMs pojawia się w payloadzie
        val morning = (1..4).map { MorningRecord(com.bioos.domain.nutrition.DayKeys.plusDays(today, -it.toLong()), 0, rmssdMs = 45.0 + it, restingBpm = 55, sleepHours = 7.0, readiness = 8) }
        val json = JSONObject(
            AiPayloadBuilder.buildSanitizedJson(
                emptyDao, UserProfileConfig(), validProfile(), dailyTargetKcal = 2800, stepsToday = 5000, rhythmJumps = 2,
                measurements = emptyList<BodyMeasurement>(), weights = emptyList<WeightEntry>(), morning = morning
            )
        )
        check(!json.has("error_type")) { "payload zwrócił błąd: $json" }
        json
    }

    @Test fun `grupy pol w katalogu to dokladnie grupy z prawdziwego payloadu trenera`() {
        val json = payload()
        assertEquals(AiDataCatalog.TRAINER_PAYLOAD_FIELDS.keys.toSet(), json.keys().asSequence().toSet())
    }

    @Test fun `pola profilu w katalogu to dokladnie pola profilu z prawdziwego payloadu`() {
        val profile = payload().getJSONObject("profile")
        assertEquals(AiDataCatalog.TRAINER_PAYLOAD_FIELDS.getValue("profile").toSet(), profile.keys().asSequence().toSet())
    }

    @Test fun `payload nie zawiera lokalizacji, zdjec ani kluczy`() {
        val text = payload().toString().lowercase()
        listOf("latitude", "longitude", "lat\"", "photo", "apikey", "api_key", "email", "rrraw").forEach { assertFalse("w payloadzie: $it", it in text) }
    }

    @Test fun `ekran informuje o kluczach lokalnie i o zaleznosci od dostawcy bez twierdzen o konkretnych politykach`() {
        assertTrue(AiDataCatalog.KEYS_LOCAL.contains("lokalnie"))
        assertTrue(AiDataCatalog.PROVIDER_TERMS.contains("zależy od dostawcy"))
        assertTrue(AiDataCatalog.PROVIDER_TERMS.contains("przeczytaj warunki"))
        // żadnych twierdzeń o politykach konkretnych firm
        val all = AiDataCatalog.PROVIDER_TERMS + AiDataCatalog.KEYS_LOCAL + AiDataCatalog.BACKUP_NOTE
        listOf("Google", "OpenAI", "nie trenuje", "nie przechowuje", "gwarantuje").forEach { assertFalse("twierdzenie: $it", it in all) }
    }

    @Test fun `kazda funkcja wysylajaca dane ma opis kiedy i co`() {
        assertTrue(AiDataCatalog.FEATURES.size >= 6)
        AiDataCatalog.FEATURES.forEach { assertTrue(it.title, it.trigger.isNotBlank() && it.sent.isNotEmpty()) }
        assertTrue(AiDataCatalog.NEVER_SENT.any { it.contains("GPS") })
    }
}
