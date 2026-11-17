package com.bioos.data.products

import com.bioos.data.db.BioDao
import com.bioos.data.db.ProductEntity
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Room ↔ domain. Aliasy zapisane jako tekst rozdzielony `|`. */
object ProductMapper {
    private const val SEP = "|"

    fun toData(e: ProductEntity) = ProductData(
        id = e.id, name = e.name, brand = e.brand, barcode = e.barcode,
        aliases = e.aliases.split(SEP).map { it.trim() }.filter { it.isNotEmpty() },
        nutrients = Nutrients100(
            kcal = e.kcal100, proteinG = e.protein100, fatG = e.fat100, carbsG = e.carbs100, fiberG = e.fiber100,
            sodiumMg = e.sodiumMg100, potassiumMg = e.potassiumMg100, magnesiumMg = e.magnesiumMg100, zincMg = e.zincMg100,
            seleniumMcg = e.seleniumMcg100, vitaminDIu = e.vitaminDIu100, omega3Mg = e.omega3Mg100
        ),
        source = e.source, confirmed = e.confirmed, pieceWeightG = e.pieceWeightG, pieceWeightDefault = e.pieceWeightDefault, pieceWeightAi = e.pieceWeightAi
    )

    /** [createdAtMs] zostaje z istniejącego wiersza przy aktualizacji. */
    fun toEntity(p: ProductData, createdAtMs: Long, updatedAtMs: Long) = ProductEntity(
        id = p.id, name = p.name, brand = p.brand, barcode = p.barcode,
        aliases = p.aliases.joinToString(SEP) { it.replace(SEP, " ") },
        kcal100 = p.nutrients.kcal, protein100 = p.nutrients.proteinG, fat100 = p.nutrients.fatG, carbs100 = p.nutrients.carbsG,
        fiber100 = p.nutrients.fiberG, sodiumMg100 = p.nutrients.sodiumMg, potassiumMg100 = p.nutrients.potassiumMg,
        magnesiumMg100 = p.nutrients.magnesiumMg, zincMg100 = p.nutrients.zincMg, seleniumMcg100 = p.nutrients.seleniumMcg,
        vitaminDIu100 = p.nutrients.vitaminDIu, omega3Mg100 = p.nutrients.omega3Mg,
        pieceWeightG = p.pieceWeightG, pieceWeightDefault = p.pieceWeightDefault, pieceWeightAi = p.pieceWeightAi, source = p.source, confirmed = p.confirmed, createdAtMs = createdAtMs, updatedAtMs = updatedAtMs
    )
}

class RoomProductStore(private val dao: BioDao) : ProductStore {
    override fun observeAll(): Flow<List<ProductData>> = dao.observeProducts().map { list -> list.map(ProductMapper::toData) }
    override suspend fun byBarcode(code: String) = dao.getProductByBarcode(code)?.let(ProductMapper::toData)
    override suspend fun get(id: Long) = dao.getProduct(id)?.let(ProductMapper::toData)
    override suspend fun insert(product: ProductData, nowMs: Long) = dao.insertProduct(ProductMapper.toEntity(product.copy(id = 0L), nowMs, nowMs))
    override suspend fun update(product: ProductData, nowMs: Long) {
        val created = dao.getProduct(product.id)?.createdAtMs ?: nowMs
        dao.updateProduct(ProductMapper.toEntity(product, created, nowMs))
    }
    override suspend fun delete(id: Long) = dao.deleteProduct(id)
}
