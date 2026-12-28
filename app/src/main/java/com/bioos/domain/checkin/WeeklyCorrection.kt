package com.bioos.domain.checkin

import com.bioos.domain.checkin.Thresholds as T
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tygodniowa Korekta — serce aplikacji. Czysta funkcja bez efektów ubocznych (wejście: sygnały + kontekst; wyjście: raport).
 *
 * Kolejność decyzji (priorytet: bezpieczeństwo > adherence > reguły masy/redukcji):
 *  1. HRV spada 2 tyg. z rzędu + sen < 6 h → deload (zamiast progresji),
 *  2. brak trendu wagi (min. 3 pomiary w tygodniu, 2 tygodnie) → „za mało danych”, żadnej zmiany,
 *  3. adherence < 70% (dieta i/lub trening; brak danych = nie da się ocenić) → najpierw adherence, bez zmian w tym obszarze,
 *  4. reguły 1–5 (masa), 6–9 (redukcja) albo M1–M5 (utrzymanie; bez pomiarów obwodów brak zmian),
 *  5. kalorie max raz na 7 dni, dolna granica kcal, max 2 zmiany naraz (reszta odłożona z powodem).
 * Kalorie zmienia istniejący silnik adaptacyjnego TDEE (przez naddatek/deficyt), objętość — istniejący planer objętości.
 */
object WeeklyCorrection {
    /**
     * Informacja w opisie raportu: waga zmienia się z przyczyn niezwiązanych z tkanką (woda, zawartość jelit, sól, węglowodany, sen, stres, ćwiczenia, u części osób
     * faza cyklu). Dlatego każda zmiana opiera się na trendzie z min. 2 tygodni, nie na pojedynczych odczytach.
     */
    const val FLUCTUATION_NOTE =
        "Waga może zmieniać się o kilka dziesiątych kilograma z dnia na dzień, a w ciągu tygodni nawet o kilka kilogramów, " +
            "z przyczyn niezwiązanych z tkanką (woda, zawartość jelit, sól, sen, stres, trening). Dlatego liczy się trend z co najmniej 2 tygodni, a nie pojedyncze odczyty."


    private val PL = Locale.forLanguageTag("pl-PL")
    private fun n1(v: Double) = String.format(PL, "%.1f", v)
    private fun n2(v: Double) = String.format(PL, "%.2f", v)
    private fun s1(v: Double) = String.format(PL, "%+.1f", v)
    private fun s2(v: Double) = String.format(PL, "%+.2f", v)
    private fun s0(v: Int) = String.format(PL, "%+d", v)
    private fun pct(v: Double) = "${(v * 100).roundToInt()}%"

    private enum class Area { DIET, TRAINING }
    private class Cand(val change: Change, val area: Area, val headline: String)

    private class Acc {
        val cands = mutableListOf<Cand>()
        val matched = mutableListOf<Int>()
        val advice = mutableListOf<String>()
        val missing = mutableListOf<String>()
        val deferred = mutableListOf<Deferred>()
        var ideal: String? = null
    }

    /** Korekta tygodniowa + (opcjonalnie) ostrożność wynikająca z dziennika cyklu ([CycleAdjust]). Reguły 1–9 i M1–M5 są niezmienione. */
    fun decide(s: Signals, c: CorrectionContext): CorrectionReport {
        val base = decideCore(s, c)
        val cy = c.cycle ?: return base
        return CycleAdjust.apply(base, s, c, cy)
    }

    private fun decideCore(s: Signals, c: CorrectionContext): CorrectionReport {
        val trends = trendLines(s)

        // ---- 1) bezpieczeństwo: deload z HRV + sen ----
        val hrv = c.hrvWeekly
        val hrvFalling = hrv.size >= 3 && hrv[0] != null && hrv[1] != null && hrv[2] != null &&
            hrv.take(3).all { it != null && it.isFinite() && it > 0.0 } &&
            hrv[0]!! <= hrv[1]!! * (1 - T.HRV_DROP) && hrv[1]!! <= hrv[2]!! * (1 - T.HRV_DROP)
        val sleep = c.sleepHours
        if (hrvFalling && sleep != null && sleep < T.SLEEP_MIN_HOURS) {
            val text = "HRV spada od 2 tygodni (${n1(hrv[2]!!)} → ${n1(hrv[1]!!)} → ${n1(hrv[0]!!)} ms), a średni sen to ${n1(sleep)} h (< ${n1(T.SLEEP_MIN_HOURS)} h). " +
                "Zamiast progresji proponuję tydzień deload (ok. 45% objętości, ciężary bez zwiększania)."
            return CorrectionReport(
                c.goal, VerdictKind.DELOAD, "Organizm jest przemęczony (HRV w dół, mało snu) — proponuję tydzień deload zamiast dokładania.",
                listOf(Change.Deload(0, text)),
                emptyList(),
                listOf("Kalorie bez zmian: priorytetem jest regeneracja, nie korekta diety.", "Białko i makro bez zmian — wynikają z wagi i celu."),
                emptyList(), trends, listOf(0)
            )
        }
        val advice0 = mutableListOf<String>()
        if (hrvFalling && sleep == null) advice0 += "HRV spada od 2 tygodni, ale brak danych o śnie — wpisuj sen codziennie na ekranie Dziś (min. 3 wpisy w ostatnich 7 dniach), żeby ocenić, czy potrzebny jest deload."

        // ---- 2) dane: bez trendu wagi nie ma korekty ----
        if (s.weightRate == null) {
            return CorrectionReport(
                c.goal, VerdictKind.INSUFFICIENT_DATA,
                "Za mało danych na korektę: potrzebne min. 3 pomiary wagi w każdym z dwóch ostatnich tygodni (i obwody co najmniej 2 tygodnie od siebie).",
                emptyList(), emptyList(),
                listOf("Kalorie, makro i trening bez zmian — decyzje dopiero po zebraniu danych."),
                advice0, trends, emptyList()
            )
        }

        // ---- 3) adherence < 70% ----
        val dietRatio = c.diet?.ratio
        val trainRatio = c.training?.ratio
        val dietBlocked = dietRatio == null || dietRatio < T.MIN_ADHERENCE
        val trainBlocked = trainRatio == null || trainRatio < T.MIN_ADHERENCE
        val adherenceLines = mutableListOf<String>()
        if (dietBlocked) adherenceLines += if (c.unknownDietDays > 0)
            "Brakuje wpisów lub pominięto dni (${c.unknownDietDays}). Za mało potwierdzonych dni z białkiem w celu, aby zmienić kalorie."
            else if (dietRatio == null) "Dieta: brak danych o adherence (zaloguj jedzenie z białkiem), więc nie zmieniam kalorii."
            else "Dieta: białko na celu w ${c.diet!!.done} z ${c.diet.total} dni (${pct(dietRatio)}) — poniżej ${pct(T.MIN_ADHERENCE)}, więc nie zmieniam kalorii."
        if (trainBlocked) adherenceLines += if (trainRatio == null) "Trening: brak planu lub danych o wykonanych treningach, więc nie zmieniam objętości."
            else "Trening: wykonano ${c.training!!.done} z ${c.training.total} zaplanowanych sesji (${pct(trainRatio)}) — poniżej ${pct(T.MIN_ADHERENCE)}, więc nie zmieniam objętości."
        if (dietBlocked && trainBlocked) {
            return CorrectionReport(
                c.goal, VerdictKind.ADHERENCE_FIRST,
                if (c.unknownDietDays > 0) "Brakuje danych do oceny tygodnia. Cele i plan pozostają bez zmian."
                else "Najpierw adherence: bez trzymania planu (dieta i trening poniżej ${pct(T.MIN_ADHERENCE)}) korekta nie ma sensu — nic nie zmieniam.",
                emptyList(), emptyList(),
                listOf("Kalorie i objętość bez zmian — najpierw uprość plan i trzymaj go przez tydzień.", "Białko i makro bez zmian — wynikają z wagi i celu."),
                advice0 + adherenceLines + "Uprość plan (mniej posiłków do logowania, krótsze treningi) zamiast zmieniać liczby.", trends, emptyList()
            )
        }

        // ---- 4) reguły ----
        val acc = Acc()
        when (c.goal) {
            Goal.MASS -> massRules(s, c, acc)
            Goal.CUT -> cutRules(s, c, acc)
            Goal.MAINTAIN -> maintainRules(s, c, acc)
        }

        // ---- 5) filtry bezpieczeństwa i limit zmian ----
        val allowed = mutableListOf<Cand>()
        var blockedByAdherence = false
        var blockedByLock = false
        for (cand in acc.cands) {
            val isKcal = cand.change is Change.KcalOffset || cand.change is Change.StepsAdvice
            when {
                cand.area == Area.DIET && dietBlocked -> { blockedByAdherence = true; acc.deferred += Deferred(cand.change.text, "najpierw adherence diety") }
                cand.area == Area.TRAINING && trainBlocked -> { blockedByAdherence = true; acc.deferred += Deferred(cand.change.text, "najpierw adherence treningu") }
                isKcal && cand.change is Change.KcalOffset && !c.kcalChangeAllowed -> { blockedByLock = true; acc.deferred += Deferred(cand.change.text, "kalorie zmieniano < 7 dni temu (maks. raz na 7 dni)") }
                else -> allowed += cand
            }
        }
        val ordered = allowed.sortedWith(compareBy({ it.change.priority }, { it.change.rule }))
        val chosen = ordered.take(T.MAX_CHANGES)
        ordered.drop(T.MAX_CHANGES).forEach { acc.deferred += Deferred(it.change.text, "maks. ${T.MAX_CHANGES} zmiany naraz") }

        val kcalChosen = chosen.any { it.change is Change.KcalOffset || it.change is Change.StepsAdvice }
        val volChosen = chosen.any { it.change is Change.Volume }
        val unchanged = mutableListOf<String>()
        if (!kcalChosen) unchanged += "Kalorie bez zmian: " + when {
            acc.ideal != null -> "wynik idealny, nie ruszam."
            blockedByLock -> "cel kcal zmieniano niedawno (maks. raz na 7 dni)."
            dietBlocked -> "najpierw adherence diety."
            else -> "brak sygnału wymagającego zmiany."
        }
        if (!volChosen) unchanged += "Objętość treningowa bez zmian: " + when {
            acc.ideal != null -> "postęp idealny."
            trainBlocked -> "najpierw adherence treningu."
            else -> "brak sygnału wymagającego zmiany."
        }
        unchanged += "Białko i makro bez zmian — liczone z wagi i celu (g/kg), nie z korekty tygodniowej."

        val (kind, verdict) = when {
            chosen.isNotEmpty() -> VerdictKind.CHANGES to (chosen.first().headline + if (chosen.size > 1) " (+${chosen.size - 1} zmiana do akceptacji)" else "")
            (blockedByAdherence || (dietBlocked || trainBlocked) && acc.cands.isNotEmpty()) && acc.ideal == null ->
                VerdictKind.ADHERENCE_FIRST to "Sygnały wskazują na zmianę, ale najpierw adherence — nic nie zmieniam, dopóki plan nie jest trzymany."
            blockedByLock && acc.ideal == null -> VerdictKind.NO_CHANGE to "Sygnały wskazują na zmianę kalorii, ale cel kcal zmieniano niedawno — wrócę do tego w kolejnym tygodniu."
            acc.ideal != null -> VerdictKind.IDEAL to acc.ideal!!
            acc.matched.isEmpty() && acc.missing.isNotEmpty() ->
                VerdictKind.INSUFFICIENT_DATA to "Za mało danych na korektę: ${acc.missing.first()}."
            else -> VerdictKind.NO_CHANGE to "Bez zmian: brak wyraźnego sygnału (waga ${s2(s.weightRate)} kg/tydz.${s.waist2w?.let { ", talia ${s1(it)} cm" } ?: ""}) — kontynuuj plan."
        }
        val advice = advice0 + acc.advice + (adherenceLines.takeIf { chosen.isEmpty() || dietBlocked || trainBlocked } ?: emptyList()) +
            acc.missing.filter { kind != VerdictKind.INSUFFICIENT_DATA }.map { "Uwaga: $it." }
        return CorrectionReport(c.goal, kind, verdict, chosen.map { it.change }, acc.deferred, unchanged, advice.distinct(), trends, acc.matched)
    }

    // =========================================================================================================
    // MASA (reguły 1–5)
    // =========================================================================================================
    private fun massRules(s: Signals, c: CorrectionContext, acc: Acc) {
        val wr = s.weightRate!!
        val w2 = s.waist2w
        val b = s.bicepsDelta
        val ch = s.chestDelta
        val th = s.thighDelta
        val cur = c.currentKcalOffset
        if (w2 == null) acc.missing += "brak trendu talii (min. 2 pomiary w odstępie ok. 2 tygodni) — reguły 1–4 pominięte"

        // Wyraźny wzrost klatki albo uda (≥ 0,4 cm): przyrost to nie sam tłuszcz, nawet gdy biceps stoi
        val otherMuscleGrowing = (ch != null && ch >= 0.4) || (th != null && th >= 0.4)
        // Reguła 4 (najbardziej szczegółowa): waga i talia rosną, biceps nie → tłuszcz, nie mięśnie
        val r4 = w2 != null && b != null && wr > T.MASS_RATE_MIN && w2 > T.WAIST_STABLE_CM && b <= T.MUSCLE_GROWTH_CM && !otherMuscleGrowing
        if (w2 != null && b == null && wr > T.MASS_RATE_MIN && w2 > T.WAIST_STABLE_CM) acc.missing += "brak trendu bicepsa (reguła 4: tłuszcz czy mięśnie)"
        // Reguła 2: za szybko i talia rośnie (nie, gdy zadziałała ostrzejsza 4)
        val r2 = !r4 && w2 != null && wr > T.MASS_RATE_MAX && w2 > T.FAT_WAIST_RISE_CM
        // Rekompozycja na masie: mięśnie rosną przy stabilnej lub spadającej talii mimo niższego przyrostu wagi — nie dokładamy kalorii.
        // Spadek talii jest tu pożądany (bez warunku |talia| ≤ 0,5); górny próg wagi to „stoi” (< 0,1 kg/tydz.), więc zakres R1 zostaje bez zmian.
        val recompMuscles = (b != null && b >= T.MUSCLE_GROWTH_CM && ((ch != null && ch >= T.MUSCLE_GROWTH_CM) || (th != null && th >= T.MUSCLE_GROWTH_CM))) ||
            ((listOfNotNull(b, ch, th).maxOrNull() ?: 0.0) >= 0.4 && (b == null || b >= 0.0) && (ch == null || ch >= 0.0) && (th == null || th >= 0.0))
        val massRecomp = !r4 && !r2 && w2 != null && w2 <= 0.2 && wr < T.STALL_RATE && wr >= -T.CUT_RATE_MAX && recompMuscles
        // Reguła 3: stagnacja 2 tyg. (waga, talia, biceps; klatka i udo nie rosną wyraźnie, to nie rekompozycja)
        val prev = s.prevWeightRate
        if (w2 != null && prev == null && abs(wr) < T.STALL_RATE && !massRecomp) acc.missing += "brak drugiego tygodnia wagi do oceny stagnacji (reguła 3)"
        val r3 = !massRecomp && w2 != null && prev != null && abs(wr) < T.STALL_RATE && abs(prev) < T.STALL_RATE && abs(w2) <= T.WAIST_STABLE_CM &&
            (b == null || abs(b) <= T.BICEPS_STABLE_CM) && (ch == null || ch < 0.4) && (th == null || th < 0.4)
        // Reguła 1: idealnie
        val growth = listOfNotNull(b, ch, th).maxOrNull()
        val r1 = w2 != null && wr in T.MASS_RATE_MIN..T.MASS_RATE_MAX && abs(w2) <= T.WAIST_STABLE_CM && growth != null && growth >= T.MUSCLE_GROWTH_CM

        if (r4) {
            acc.matched += 4
            // Reguła obniża naddatek do zera — gdy naddatku już nie ma (offset ≤ 0), nic nie zmieniamy (zmiana podniosłaby kalorie).
            if (cur <= 0) acc.advice += "Kalorie są już na poziomie utrzymania lub niżej (${s0(cur)} kcal względem TDEE) — nie zmieniam ich; popraw bodziec treningowy."
            val change = if (cur <= 0) null else kcalChange(4, c, -cur, minOffset = 0, maxOffset = null, acc) { from, to, d ->
                "Waga ${s2(wr)} kg/tydz. i talia ${s1(w2!!)} cm rosną, a biceps nie (${s1(b!!)} cm) — to tłuszcz, nie mięśnie. " +
                    "Sprowadzam kalorie do poziomu utrzymania: naddatek ${s0(from)} → ${s0(to)} kcal względem TDEE (${s0(d)} kcal)."
            }
            change?.let { acc.cands += Cand(it, Area.DIET, "Przybywa tłuszczu, nie mięśni — sprowadzam kalorie do poziomu utrzymania.") }
            acc.advice += "Sprawdź białko (min. 1,6 g/kg) i zapas powtórzeń (RIR 1–3) — bez bodźca mięśnie nie rosną nawet przy nadwyżce."
        }
        if (r2) {
            acc.matched += 2
            val d = if (w2!! > 1.5) T.KCAL_BIG else T.KCAL_SMALL
            val change = kcalChange(2, c, -d, minOffset = T.MASS_MIN_OFFSET, maxOffset = null, acc) { from, to, delta ->
                "Waga ${s2(wr)} kg/tydz. (> ${n2(T.MASS_RATE_MAX)}) i talia ${s1(w2)} cm w 2 tyg. — za dużo tłuszczu. " +
                    "Zmniejszam naddatek o ${abs(delta)} kcal (${s0(from)} → ${s0(to)} względem TDEE). Białko bez zmian."
            }
            change?.let { acc.cands += Cand(it, Area.DIET, "Za szybki przyrost z tłuszczem — zmniejszam naddatek o ${abs(it.deltaKcal)} kcal.") }
        }
        if (r3) {
            acc.matched += 3
            val kcal = kcalChange(3, c, T.KCAL_SMALL, minOffset = null, maxOffset = T.MASS_MAX_OFFSET, acc) { from, to, delta ->
                "Waga (${s2(wr)} i ${s2(prev!!)} kg/tydz.), talia (${s1(w2!!)} cm)${b?.let { " i biceps (${s1(it)} cm)" } ?: ""} stoją od 2 tygodni, adherence w normie — " +
                    "dokładam ${delta} kcal naddatku (${s0(from)} → ${s0(to)} względem TDEE)."
            }
            kcal?.let { acc.cands += Cand(it, Area.DIET, "Postęp stoi od 2 tygodni — dokładam ${it.deltaKcal} kcal naddatku.") }
            if (kcal == null) acc.advice += when {
                c.currentKcalOffset >= T.MASS_MAX_OFFSET -> "Naddatek jest już na górnej granicy (${T.MASS_MAX_OFFSET} kcal) — zamiast kalorii zadziała objętość."
                else -> "Dzienny cel osiągnął limit ${DailyTargets.CEILING_KCAL} kcal. Przesunięcie ${s0(c.currentKcalOffset)} kcal pozostaje bez zmian."
            }
            laggingVolume(s, c, acc, rule = 3)?.let { acc.cands += it }
        }
        if (r1) {
            acc.matched += 1
            acc.ideal = "Idealnie: waga ${s2(wr)} kg/tydz., talia ${s1(w2!!)} cm, mięśnie rosną — bez zmian."
        }
        if (massRecomp && !r1) {
            acc.matched += 1
            acc.ideal = "Rekompozycja: mięśnie rosną przy stabilnej lub spadającej talii (${s1(w2!!)} cm) mimo niższego przyrostu wagi (${s2(wr)} kg/tydz.) — nie dokładam kalorii."
        }

        // Reguła 5: biceps odstaje od klatki (okno 4 tyg.) — niezależna od pozostałych (tylko gdy biceps jest w planie)
        val cb = s.chestDelta4w
        val bb = s.bicepsDelta4w
        if (cb != null && bb != null && cb - bb >= T.LAG_GAP_CM && MuscleGroup.BICEPS in c.plannedGroups) {
            acc.matched += 5
            val gap = cb - bb
            val extra = when { gap >= T.LAG_GAP_HUGE_CM -> 4; gap >= T.LAG_GAP_BIG_CM -> 3; else -> 2 }
            volumeChange(5, MuscleGroup.BICEPS, extra, moveFirst = true, c, acc, lagging = true) { applied ->
                "Biceps odstaje od klatki: w 4 tygodnie klatka ${s1(cb)} cm, biceps ${s1(bb)} cm. Dokładam $applied serie bicepsa tygodniowo i ustawiam biceps na początku sesji."
            }?.let { acc.cands += Cand(it, Area.TRAINING, "Biceps odstaje od klatki — dokładam ${it.extraSets} serie bicepsa.") }
        }

        // Strażnik proporcji talia / wzrost (WHtR >= 0,50) na masie
        val whtr = s.waistToHeightRatio
        if (whtr != null && whtr >= T.WHTR_CAUTION) {
            acc.advice += "Stosunek talii do wzrostu wynosi ${n2(whtr)} (≥ ${n2(T.WHTR_CAUTION)}) — ostrożnie z nadwyżką kaloryczną, priorytetem jest kontrola obwodu talii."
        }
    }

    // =========================================================================================================
    // REDUKCJA (reguły 6–9)
    // =========================================================================================================
    private fun cutRules(s: Signals, c: CorrectionContext, acc: Acc) {
        val wr = s.weightRate!!
        val w2 = s.waist2w
        val b = s.bicepsDelta
        val ch = s.chestDelta
        val cur = c.currentKcalOffset
        if (w2 == null) acc.missing += "brak trendu talii (min. 2 pomiary w odstępie ok. 2 tygodni) — reguły 6, 8 i 9 pominięte"

        // Reguła 7: spada za szybko i mięśnie też → deficyt za duży
        val muscleFalling = (b != null && b <= -T.MUSCLE_LOSS_CM) || (ch != null && ch <= -T.MUSCLE_LOSS_CM)
        val r7 = wr < -T.CUT_TOO_FAST && muscleFalling
        if (wr < -T.CUT_TOO_FAST && b == null && ch == null) acc.missing += "brak trendu bicepsa/klatki (reguła 7: czy tracisz mięśnie)"
        // Reguła 9: spada, ale siła wyraźnie spada → ochrona mięśni
        val sc = c.strengthChangePct
        val r9 = w2 != null && wr <= -T.STALL_RATE && w2 <= -T.CUT_WAIST_FALL_CM && sc != null && sc <= -T.STRENGTH_DROP
        // Reguła 8: stagnacja 2 tyg. (waga i talia)
        val prev = s.prevWeightRate
        if (w2 != null && prev == null && abs(wr) < T.STALL_RATE) acc.missing += "brak drugiego tygodnia wagi do oceny stagnacji (reguła 8)"
        val r8 = w2 != null && prev != null && abs(wr) < T.STALL_RATE && abs(prev) < T.STALL_RATE && abs(w2) <= T.WAIST_STABLE_CM
        // Reguła 6: idealnie
        val r6 = w2 != null && wr <= -T.CUT_RATE_MIN && wr >= -T.CUT_RATE_MAX && w2 <= -T.CUT_WAIST_FALL_CM && (b == null || b >= -T.BICEPS_STABLE_CM) && !r9

        if (r7) {
            acc.matched += 7
            val d = if (wr < -T.CUT_VERY_FAST) T.KCAL_BIG else T.KCAL_SMALL
            kcalChange(7, c, d, minOffset = null, maxOffset = T.CUT_MIN_DEFICIT, acc) { from, to, delta ->
                "Waga spada o ${n2(abs(wr))} kg/tydz. (> ${n2(T.CUT_TOO_FAST)}) i obwody mięśni spadają (${listOfNotNull(b?.let { "biceps ${s1(it)}" }, ch?.let { "klatka ${s1(it)}" }).joinToString(", ")} cm) — deficyt za duży. " +
                    "Podnoszę kalorie o $delta (deficyt ${s0(from)} → ${s0(to)} kcal względem TDEE). Białko zostaje w zakresie 2,0–2,4 g/kg."
            }?.let { acc.cands += Cand(it, Area.DIET, "Deficyt za duży i tracisz mięśnie — podnoszę kalorie o ${it.deltaKcal}.") }
        }
        if (r9) {
            acc.matched += 9
            val group = c.weakestGroup?.takeIf { it in c.plannedGroups }
            if (group != null) {
                volumeChange(9, group, T.VOLUME_SMALL, moveFirst = false, c, acc, lagging = false) { applied ->
                    "Waga i talia spadają (${s2(wr)} kg/tydz., talia ${s1(w2!!)} cm), ale siła spadła o ${pct(abs(sc!!))} w 4 tyg. — chronię mięśnie: " +
                        "nie pogłębiam deficytu i dokładam $applied serie dla grupy „${group.label}”."
                }?.let { acc.cands += Cand(it, Area.TRAINING, "Siła spada przy redukcji — nie tnę dalej i dokładam serie dla „${group.label}”.") }
            }
            acc.advice += "Siła spadła o ${pct(abs(sc!!))} w 4 tyg.: nie pogłębiaj deficytu, zadbaj o sen (7–9 h) i białko 2,0–2,4 g/kg."
        }
        if (r8) {
            acc.matched += 8
            val lowerKcal = kcalChange(8, c, -T.KCAL_SMALL, minOffset = T.CUT_MAX_DEFICIT, maxOffset = null, acc, quiet = true) { from, to, delta ->
                "Waga (${s2(wr)} i ${s2(prev!!)} kg/tydz.) i talia (${s1(w2!!)} cm) stoją od 2 tygodni — pogłębiam deficyt o ${abs(delta)} kcal (${s0(from)} → ${s0(to)} względem TDEE)."
            }
            if (lowerKcal != null) {
                acc.cands += Cand(lowerKcal, Area.DIET, "Redukcja stoi od 2 tygodni — pogłębiam deficyt o ${abs(lowerKcal.deltaKcal)} kcal.")
            } else {
                val ad = c.diet?.ratio
                if (ad != null && ad >= T.STEPS_MIN_ADHERENCE) {
                    acc.cands += Cand(
                        Change.StepsAdvice(8, T.STEPS_EXTRA,
                            "Waga i talia stoją od 2 tygodni, a deficyt jest już na granicy (${s0(cur)} kcal względem TDEE / próg ${c.kcalFloor} kcal) — zamiast cięcia kalorii dodaj ok. ${T.STEPS_EXTRA} kroków dziennie (adherence ${pct(ad)})."),
                        Area.DIET, "Redukcja stoi, a deficyt na granicy — dodaj ok. ${T.STEPS_EXTRA} kroków dziennie."
                    )
                } else {
                    acc.deferred += Deferred("Pogłębienie deficytu lub +${T.STEPS_EXTRA} kroków", "deficyt na granicy, a adherence poniżej ${pct(T.STEPS_MIN_ADHERENCE)} — najpierw adherence")
                }
            }
        }
        if (r6 && !r7 && !r9 && !r8) {
            acc.matched += 6
            acc.ideal = "Idealnie: waga ${s2(wr)} kg/tydz., talia ${s1(w2!!)} cm${b?.let { ", biceps ${s1(it)} cm" } ?: ""} — bez zmian."
        }
    }

    // =========================================================================================================
    // UTRZYMANIE (reguły M1–M5, zatwierdzone przez użytkownika; M4 ma pierwszeństwo przed M3)
    // =========================================================================================================
    /**
     * M1 bez zmian: waga ±0,25 kg/tydz. przez 2 tygodnie i talia ±0,5 cm.
     * M2 za dużo: waga > +0,25 kg/tydz. przez 2 tygodnie i talia ≥ +1 cm → −150 kcal.
     * M3 za mało: waga < −0,25 kg/tydz. przez 2 tygodnie i siła nie rośnie → +150 kcal.
     * M4 ochrona mięśni: siła −5% lub więcej w 4 tyg. i waga spada → +150 kcal (adherence sprawdza bramka globalna).
     * M5 rekompozycja: biceps i klatka rosną (≥ +0,2 cm) przy stabilnej talii → bez zmian.
     * Kolejność przy konflikcie: M4 → M2 → M5 → M3 → M1 (reguła zmieniająca kalorie wyprzedza „bez zmian”, a rosnące mięśnie wyprzedzają M3).
     * Bez trendu talii (brak pomiarów obwodów) w utrzymaniu nie zmieniamy niczego.
     */
    private fun maintainRules(s: Signals, c: CorrectionContext, acc: Acc) {
        val wr = s.weightRate!!
        val w2 = s.waist2w
        if (w2 == null) {
            acc.missing += "brak pomiarów obwodów (talia, 2 pomiary w odstępie ok. 2 tygodni) — w utrzymaniu bez pomiarów niczego nie zmieniam"
            return
        }
        val prev = s.prevWeightRate
        val b = s.bicepsDelta
        val ch = s.chestDelta
        val sc = c.strengthChangePct

        val r4 = sc != null && sc <= -T.STRENGTH_DROP && wr <= -T.STALL_RATE
        val r2 = prev != null && wr > T.MAINT_RATE && prev > T.MAINT_RATE && w2 >= T.FAT_WAIST_RISE_CM
        val r5 = b != null && ch != null && b >= T.MUSCLE_GROWTH_CM && ch >= T.MUSCLE_GROWTH_CM && abs(w2) <= T.WAIST_STABLE_CM
        val r3 = prev != null && wr < -T.MAINT_RATE && prev < -T.MAINT_RATE && sc != null && sc <= 0.0
        val r1 = prev != null && abs(wr) <= T.MAINT_RATE && abs(prev) <= T.MAINT_RATE && abs(w2) <= T.WAIST_STABLE_CM

        if (prev == null && abs(wr) > T.MAINT_RATE) acc.missing += "brak drugiego tygodnia wagi do oceny trendu (reguły M1–M3)"
        if (wr <= -T.MAINT_RATE && sc == null && !r4) acc.missing += "brak trendu siły (reguły M3 i M4: czy to utrata mięśni)"

        when {
            r4 -> {
                acc.matched += 4
                kcalChange(4, c, T.KCAL_SMALL, minOffset = null, maxOffset = T.MAINT_MAX_OFFSET, acc) { from, to, delta ->
                    "Siła spadła o ${pct(abs(sc!!))} w 4 tyg., a waga spada (${s2(wr)} kg/tydz.) — chronię mięśnie: podnoszę kalorie o $delta " +
                        "(${s0(from)} → ${s0(to)} kcal względem TDEE)."
                }?.let { acc.cands += Cand(it, Area.DIET, "Siła spada przy spadku wagi — podnoszę kalorie o ${it.deltaKcal}.") }
                acc.advice += "Sprawdź adherence (białko ≥ 1,6 g/kg, regularne treningi) i sen — to najczęstsze przyczyny spadku siły."
                if (r3) acc.advice += "Reguła M3 (waga spada 2 tygodnie) też się spełnia, ale M4 (ochrona mięśni) ma pierwszeństwo — jedna zmiana kalorii."
            }
            r2 -> {
                acc.matched += 2
                kcalChange(2, c, -T.KCAL_SMALL, minOffset = T.MAINT_MIN_OFFSET, maxOffset = null, acc) { from, to, delta ->
                    "Waga rośnie od 2 tygodni (${s2(wr)} i ${s2(prev!!)} kg/tydz.), talia ${s1(w2)} cm — to nie jest utrzymanie. " +
                        "Zmniejszam kalorie o ${abs(delta)} (${s0(from)} → ${s0(to)} kcal względem TDEE)."
                }?.let { acc.cands += Cand(it, Area.DIET, "Waga i talia rosną przy utrzymaniu — zmniejszam kalorie o ${abs(it.deltaKcal)}.") }
            }
            r5 -> {
                acc.matched += 5
                if (r1) acc.matched += 1
                acc.ideal = "Rekompozycja: biceps ${s1(b!!)} cm i klatka ${s1(ch!!)} cm rosną przy stabilnej talii (${s1(w2)} cm) — bez zmian."
            }
            r3 -> {
                acc.matched += 3
                kcalChange(3, c, T.KCAL_SMALL, minOffset = null, maxOffset = T.MAINT_MAX_OFFSET, acc) { from, to, delta ->
                    "Waga spada od 2 tygodni (${s2(wr)} i ${s2(prev!!)} kg/tydz.), a siła nie rośnie (${s1(sc!! * 100)}%) — to nie jest utrzymanie. " +
                        "Podnoszę kalorie o $delta (${s0(from)} → ${s0(to)} kcal względem TDEE)."
                }?.let { acc.cands += Cand(it, Area.DIET, "Waga spada przy utrzymaniu, a siła nie rośnie — podnoszę kalorie o ${it.deltaKcal}.") }
            }
            r1 -> {
                acc.matched += 1
                acc.ideal = "Utrzymanie działa: waga ${s2(wr)} i ${s2(prev!!)} kg/tydz., talia ${s1(w2)} cm — bez zmian."
            }
        }
    }

    // =========================================================================================================
    // Narzędzia
    // =========================================================================================================

    /**
     * Zmiana naddatku/deficytu w kcal z ograniczeniami: granice naddatku/deficytu, dolna granica kalorii i kierunek zmiany.
     * Zwraca null (z jawnym powodem w [Acc.deferred], chyba że [quiet]), gdy po ograniczeniach zmiana nic by nie zmieniła.
     */
    private fun kcalChange(
        rule: Int, c: CorrectionContext, wantedDelta: Int, minOffset: Int?, maxOffset: Int?, acc: Acc, quiet: Boolean = false,
        text: (from: Int, to: Int, delta: Int) -> String
    ): Change.KcalOffset? {
        val cur = c.currentKcalOffset
        val proposed = cur.toLong() + wantedDelta
        if (proposed !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            if (!quiet) acc.deferred += Deferred("Korekta kalorii", "Sprawdź zakres ręcznego przesunięcia celu.")
            return null
        }
        var newOffset = proposed.toInt()
        minOffset?.let { newOffset = max(newOffset, it) }
        maxOffset?.let { newOffset = min(newOffset, it) }
        val difference = newOffset.toLong() - cur
        if (difference !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) return null
        var delta = difference.toInt()
        if (delta > 0 && c.targetKcal != null) {
            delta = min(delta, (DailyTargets.CEILING_KCAL - c.targetKcal).coerceAtLeast(0))
            newOffset = cur + delta
        }
        if (delta < 0 && c.targetKcal != null) {
            val room = c.targetKcal - c.kcalFloor // ile kcal można jeszcze zabrać do dolnej granicy
            delta = if (room <= 0) 0 else max(delta, -room)
            newOffset = cur + delta
        }
        val wrongDirection = (wantedDelta < 0 && delta >= 0) || (wantedDelta > 0 && delta <= 0)
        if (wrongDirection || delta == 0) {
            if (!quiet) acc.deferred += Deferred("Zmiana naddatku/deficytu o ${s0(wantedDelta)} kcal", when {
                wantedDelta > 0 && (c.targetKcal ?: 0) >= DailyTargets.CEILING_KCAL ->
                    "Cel dzienny osiągnął górny limit ${DailyTargets.CEILING_KCAL} kcal."
                wantedDelta < 0 && (c.targetKcal ?: Int.MAX_VALUE) <= c.kcalFloor ->
                    "Cel dzienny osiągnął dolny limit ${c.kcalFloor} kcal."
                else -> "Osiągnięta została granica bezpieczeństwa korekty względem TDEE."
            })
            return null
        }
        return Change.KcalOffset(rule, newOffset, delta, text(cur, newOffset, delta))
    }

    /** Dodatkowe serie dla grupy z limitem [Thresholds.MAX_EXTRA_SETS_PER_GROUP]; null, gdy limit wyczerpany. */
    private fun volumeChange(
        rule: Int, group: MuscleGroup, wantedExtra: Int, moveFirst: Boolean, c: CorrectionContext, acc: Acc, lagging: Boolean,
        text: (applied: Int) -> String
    ): Change.Volume? {
        val already = c.activeExtraSets[group] ?: 0
        val applied = min(wantedExtra, T.MAX_EXTRA_SETS_PER_GROUP - already)
        if (applied <= 0) {
            acc.deferred += Deferred("+$wantedExtra serie dla „${group.label}”", "limit dodatkowych serii dla grupy (${T.MAX_EXTRA_SETS_PER_GROUP}/tydz.) już wykorzystany")
            return null
        }
        return Change.Volume(rule, group, applied, moveFirst, text(applied), lagging)
    }

    /** Reguła 3 (C18): +2 serie dla najwolniej rosnącej grupy spośród bicepsa, klatki, uda (czworogłowe) i łydki, ALE tylko z grup obecnych w planie ([CorrectionContext.plannedGroups]). */
    private fun laggingVolume(s: Signals, c: CorrectionContext, acc: Acc, rule: Int): Cand? {
        val options = listOfNotNull(
            s.bicepsDelta?.let { MuscleGroup.BICEPS to it }, s.chestDelta?.let { MuscleGroup.CHEST to it },
            s.thighDelta?.let { MuscleGroup.QUADS to it }, s.calfDelta?.let { MuscleGroup.CALVES to it }
        ).filter { it.first in c.plannedGroups }
        val (group, delta) = options.minByOrNull { it.second } ?: return null
        val ch = volumeChange(rule, group, T.VOLUME_SMALL, moveFirst = false, c, acc, lagging = false) { applied ->
            "Najwolniej rośnie „${group.label}” (${s1(delta)} cm w 2–4 tyg.) — dokładam $applied serie tygodniowo."
        } ?: return null
        return Cand(ch, Area.TRAINING, "Postęp stoi — dokładam ${ch.extraSets} serie dla „${group.label}”.")
    }

    private fun trendLines(s: Signals): List<String> = buildList {
        s.weightRate?.let { rate ->
            val pctPart = s.weightRatePct?.let { " (${s2(it)}% masy/tydz.)" }.orEmpty()
            add("Waga (średnia 7 dni vs poprzednie 7): ${s2(rate)} kg/tydz.$pctPart")
        } ?: add("Waga: za mało pomiarów (min. 3 w tygodniu).")
        s.prevWeightRate?.let { add("Poprzedni tydzień: ${s2(it)} kg/tydz.") }
        s.waist2w?.let { add("Talia (2 tyg.): ${s1(it)} cm") } ?: add("Talia: potrzebne 2 pomiary w odstępie ok. 2 tygodni.")
        s.waistToHeightRatio?.let { add("Talia / wzrost (WHtR): ${n2(it)}") }
        s.bicepsDelta?.let { add("Biceps (2–4 tyg.): ${s1(it)} cm") }
        s.chestDelta?.let { add("Klatka (2–4 tyg.): ${s1(it)} cm") }
        s.thighDelta?.let { add("Udo (2–4 tyg.): ${s1(it)} cm") }
        if (s.chestDelta4w != null && s.bicepsDelta4w != null) add("Klatka vs biceps (4 tyg.): ${s1(s.chestDelta4w)} vs ${s1(s.bicepsDelta4w)} cm")
    }
}
