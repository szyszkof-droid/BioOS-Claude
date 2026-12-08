package com.bioos.domain.voice

/**
 * Polecenie głosowe „stop” / „stop i wyślij” w sesji kuchennej (zgłoszenie z testu na telefonie: „2 jajka i 100 g twarogu stop” szło do asystenta jako tekst zamiast zakończyć sesję).
 * „wyślij” (samo) = polecenie główne od 2026-11-25; „stop i wyślij” zostaje synonimem. „stop” też niczego nie odrzuca (odrzucenie to osobna akcja „Odrzuć” w UI).
 * Polecenie jest na KOŃCU wypowiedzi albo jest całą wypowiedzią: reszta tekstu przed nim jest normalnie przetwarzana, potem sesja się kończy (wypowiedzi w kolejce są dokończone — nic nie ginie).
 * „stop i wyślij” = to samo z jawnym zamiarem wysłania wszystkiego, co już nagrano (w sesji wypowiedzi i tak idą po kolei, więc skutek jest taki sam; rozróżnienie służy komunikatowi).
 */
object VoiceStop {
    data class Result(val remainder: String, val send: Boolean)

    private const val L = "(?<![\\p{L}])"
    private val TAIL = Regex("(?i)(?:^|[\\s,.;:!?-])$L(stop(?:\\s+i\\s+wy[sś]lij)?|zatrzymaj(?:\\s+i\\s+wy[sś]lij)?|koniec(?:\\s+sesji)?|wy[sś]lij(?:\\s+i\\s+(?:stop|zako[nń]cz))?)[\\s.,;:!?]*$")

    /** null = to nie jest polecenie zatrzymania; inaczej tekst przed poleceniem (może być pusty) i czy użyto „wyślij”. */
    fun parse(text: String): Result? {
        val t = text.trim(); if (t.isEmpty()) return null
        val m = TAIL.find(t) ?: return null
        val cmd = m.groupValues[1].lowercase()
        // „koniec” bywa zwykłym słowem („koniec dnia”): polecenie jest tylko na końcu wypowiedzi (regex ma kotwicę końca), a w środku zdania nie jest rozpoznawane
        val remainder = t.substring(0, m.range.first).trim().trimEnd(',', '.', ';', ':', '-', '!', '?').trim()
        return Result(remainder, send = Regex("wy[sś]lij").containsMatchIn(cmd))
    }
}
