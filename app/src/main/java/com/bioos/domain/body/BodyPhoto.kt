package com.bioos.domain.body

enum class PhotoAngle(val label: String) { FRONT("Przód"), SIDE("Bok"), BACK("Tył") }

/** Zdjęcie sylwetki; [fileName] względem prywatnego katalogu `photos` aplikacji (nie galerii). */
data class BodyPhoto(val id: Long, val dayKey: String, val timestampMs: Long, val angle: PhotoAngle, val fileName: String)
