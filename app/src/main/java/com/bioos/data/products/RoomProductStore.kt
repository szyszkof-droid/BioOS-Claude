package com.bioos.data.products

import com.bioos.data.db.BioDao
import com.bioos.data.db.ProductEntity
import com.bioos.data.db.ProductMicroEntity
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroSource
import kotlinx.coroutines.flow.combine
import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Room ↔ domain. Aliasy zapisane jako tekst rozdzielony `|`. */
object ProductMapper {
    private const val SEP = "|"

    fun toData(e: ProductEntity): ProductData {
        val nutrients = Nutrients100(
            kcal = e.kcal100, proteinG = e.protein100, fatG = e.fat100, carbsG = e.carbs100, fiberG = e.fiber100,
            sodiumMg = e.sodiumMg100, potassiumMg = e.potassiumMg100, magnesiumMg = e.magnesiumMg100, zincMg = e.zincMg100,
            seleniumMcg = e.seleniumMcg100, vitaminDIu = e.vitaminDIu100, omega3Mg = e.omega3Mg100
        )
        val inferredNote = if (!e.confirmed && e.source == ProductSource.OFF) DataQuality.onlineOffQualityNote(nutrients) else null
        return ProductData(
            id = e.id, name = e.name, brand = e.brand, barcode = e.barcode,
            aliases = e.aliases.split(SEP).map { it.trim() }.filter { it.isNotEmpty() },
            nutrients = nutrients,
            source = e.source, confirmed = e.confirmed, pieceWeightG = e.pieceWeightG, pieceWeightDefault = e.pieceWeightDefault, pieceWeightAi = e.pieceWeightAi,
            cupG = e.cupG, tbspG = e.tbspG, tspG = e.tspG, densityGPerMl = e.densityGPerMl, portionBased = e.portionBased, portionLabel = e.portionLabel,
            qualityNote = inferredNote
        )
    }

    /** [createdAtMs] zostaje z istniejącego wiersza przy aktualizacji. */
    fun toEntity(p: ProductData, createdAtMs: Long, updatedAtMs: Long) = ProductEntity(
        id = p.id, name = p.name, brand = p.brand, barcode = p.barcode,
        aliases = p.aliases.joinToString(SEP) { it.replace(SEP, " ") },
        kcal100 = p.nutrients.kcal, protein100 = p.nutrients.proteinG, fat100 = p.nutrients.fatG, carbs100 = p.nutrients.carbsG,
        fiber100 = p.nutrients.fiberG, sodiumMg100 = p.nutrients.sodiumMg, potassiumMg100 = p.nutrients.potassiumMg,
        magnesiumMg100 = p.nutrients.magnesiumMg, zincMg100 = p.nutrients.zincMg, seleniumMcg100 = p.nutrients.seleniumMcg,
        vitaminDIu100 = p.nutrients.vitaminDIu, omega3Mg100 = p.nutrients.omega3Mg,
        pieceWeightG = p.pieceWeightG, pieceWeightDefault = p.pieceWeightDefault, pieceWeightAi = p.pieceWeightAi, source = p.source, confirmed = p.confirmed, createdAtMs = createdAtMs, updatedAtMs = updatedAtMs,
        cupG = p.cupG, tbspG = p.tbspG, tspG = p.tspG, densityGPerMl = p.densityGPerMl, portionBased = p.portionBased, portionLabel = p.portionLabel
    )
}

/** Wiersze `product_micro` ↔ mapa pochodzenia w [ProductData.micro]. Nieznane/uszkodzone wiersze są pomijane (nie psują odczytu produktu). */
object MicroRowMapper {
    fun toMap(rows: List<ProductMicroEntity>): Map<Micro, MicroEntry> = buildMap {
        for (r in rows) {
            val m = Micro.byKey(r.nutrient) ?: continue
            val src = MicroSource.values().firstOrNull { it.name == r.source } ?: continue
            val conf = MicroConfidence.values().firstOrNull { it.name == r.confidence } ?: continue
            put(m, MicroEntry(r.value, src, conf, r.updatedAtMs))
        }
    }

    fun toRows(productId: Long, micro: Map<Micro, MicroEntry>): List<ProductMicroEntity> =
        micro.map { (m, e) -> ProductMicroEntity(productId, m.key, e.value.takeUnless { m.legacy }, e.source.name, e.confidence.name, e.updatedAtMs) }
}

class RoomProductStore(private val dao: BioDao) : ProductStore {
    override fun observeAll(): Flow<List<ProductData>> =
        combine(dao.observeProducts(), dao.observeProductMicro()) { list, rows ->
            val byProduct = rows.groupBy { it.productId }
            list.map { e -> ProductMapper.toData(e).let { d -> byProduct[e.id]?.let { r -> d.copy(micro = MicroRowMapper.toMap(r)) } ?: d } }
        }
    override suspend fun byBarcode(code: String) = dao.getProductByBarcode(code)?.let { withMicro(ProductMapper.toData(it)) }
    override suspend fun get(id: Long) = dao.getProduct(id)?.let { withMicro(ProductMapper.toData(it)) }
    override suspend fun insert(product: ProductData, nowMs: Long): Long {
        val id = dao.insertProduct(ProductMapper.toEntity(product.copy(id = 0L), nowMs, nowMs))
        if (product.micro.isNotEmpty()) dao.upsertProductMicro(MicroRowMapper.toRows(id, product.micro))
        return id
    }
    override suspend fun update(product: ProductData, nowMs: Long) {
        val created = dao.getProduct(product.id)?.createdAtMs ?: nowMs
        dao.updateProduct(ProductMapper.toEntity(product, created, nowMs))
        if (product.micro.isNotEmpty()) dao.upsertProductMicro(MicroRowMapper.toRows(product.id, product.micro))
    }
    override suspend fun compareAndUpdate(expected: ProductData, product: ProductData, nowMs: Long) =
        dao.replaceCurrentProduct(expected, product, nowMs)
    override suspend fun rename(id: Long, name: String, nowMs: Long) = dao.renameProduct(id, name, nowMs) == 1
    override suspend fun delete(id: Long) = dao.deleteProduct(id)
    override suspend fun findByNameSource(name: String, source: String) = dao.getProductByNameSource(name, source)?.let { withMicro(ProductMapper.toData(it)) }

    private suspend fun withMicro(d: ProductData): ProductData = dao.getProductMicro(d.id).takeIf { it.isNotEmpty() }?.let { d.copy(micro = MicroRowMapper.toMap(it)) } ?: d
}

/** Cache prób uzupełniania mikro i licznik zapytań AI na dobę (tabela `micro_fill_log`). */
class RoomMicroLogStore(private val dao: BioDao) : com.bioos.data.micro.MicroLogStore {
    override suspend fun get(key: String) = dao.getMicroLog(key)?.let { com.bioos.data.micro.MicroFillLogEntry(it.productKey, it.attemptedAtMs, it.aiAsked) }
    override suspend fun put(entry: com.bioos.data.micro.MicroFillLogEntry) = dao.putMicroLog(com.bioos.data.db.MicroFillLogEntity(entry.key, entry.attemptedAtMs, entry.aiAsked))
    override suspend fun aiQueriesSince(sinceMs: Long) = dao.countMicroAiSince(sinceMs)
}
