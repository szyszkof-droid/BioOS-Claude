package com.bioos.data.body

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BodyMapperTest {
    @Test fun `wszystkie miejsca przechodza przez encje i z powrotem, puste miejsca znikaja`() {
        val readings = Site.entries.mapIndexed { i, s -> s to Reading(30.0 + i, 30.5 + i) }.toMap()
        val m = BodyMeasurement("2026-03-01", 123L, readings, 57, 61.5f)
        val back = BodyMapper.toDomain(BodyMapper.toEntity(m))
        assertEquals(m.dayKey, back.dayKey)
        assertEquals(57, back.morningRestingBpm); assertEquals(61.5f, back.morningRmssdMs)
        Site.entries.forEach { s -> assertEquals(s.name, readings[s]!!.average!!, back.avg(s)!!, 1e-4) }

        val sparse = BodyMapper.toDomain(BodyMapper.toEntity(BodyMeasurement("2026-03-02", 1L, mapOf(Site.WAIST to Reading(84.0, null)))))
        assertEquals(setOf(Site.WAIST), sparse.readings.keys)
        assertNull(sparse.readings[Site.WAIST]!!.b)
    }
}
