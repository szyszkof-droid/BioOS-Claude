package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OffParserTest {
    private val full = """{"status":1,"product":{"product_name_pl":"Serek wiejski","product_name":"Cottage cheese","brands":"Piątnica,Inna",
        "nutriments":{"energy-kcal_100g":98,"proteins_100g":11,"fat_100g":4,"carbohydrates_100g":3.5,"fiber_100g":0,"sodium_100g":0.3,"potassium_100g":0.1}}}"""

    @Test fun `pelny produkt - polska nazwa, pierwsza marka, mikro przeliczone na mg`() {
        val p = (OffParser.parse("5901234123457", full) as OffResult.Found).product
        assertEquals("Serek wiejski", p.name); assertEquals("Piątnica", p.brand)
        assertEquals(98.0, p.nutrients.kcal, 0.0)
        assertEquals(300.0, p.nutrients.sodiumMg!!, 1e-9)
        assertEquals(100.0, p.nutrients.potassiumMg!!, 1e-9)
        assertNull(p.nutrients.magnesiumMg)
        assertEquals(ProductSource.OFF, p.source); assertFalse(p.confirmed)
        assertEquals("5901234123457", p.barcode)
    }

    @Test fun `brak kcal ale jest kJ - przeliczenie w kodzie`() {
        val j = """{"status":1,"product":{"product_name":"Produkt X","nutriments":{"energy_100g":418.4,"proteins_100g":1,"fat_100g":1,"carbohydrates_100g":20}}}"""
        val p = (OffParser.parse("1", j) as OffResult.Found).product
        assertEquals(100.0, p.nutrients.kcal, 0.0)
    }

    @Test fun `brak makro - Incomplete, nic nie zgadujemy`() {
        val j = """{"status":1,"product":{"product_name":"Cos","nutriments":{"energy-kcal_100g":100}}}"""
        assertTrue(OffParser.parse("1", j) is OffResult.Incomplete)
        assertTrue(OffParser.parse("1", """{"status":1,"product":{"product_name":"Cos"}}""") is OffResult.Incomplete)
    }

    @Test fun `dane wewnetrznie sprzeczne - Incomplete`() {
        val j = """{"status":1,"product":{"product_name":"Cos","nutriments":{"energy-kcal_100g":100,"proteins_100g":80,"fat_100g":80,"carbohydrates_100g":10}}}"""
        assertTrue(OffParser.parse("1", j) is OffResult.Incomplete)
    }

    @Test fun `status 0 - NotFound, zly JSON - Invalid`() {
        assertTrue(OffParser.parse("1", """{"status":0,"status_verbose":"product not found"}""") is OffResult.NotFound)
        assertTrue(OffParser.parse("1", "<html>") is OffResult.Invalid)
    }
}
