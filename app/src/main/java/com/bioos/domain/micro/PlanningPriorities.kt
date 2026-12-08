package com.bioos.domain.micro

/** Hierarchia priorytetów dla jadłospisów, posiłków i sugestii (AI i kod). Jeden tekst wstawiany do wszystkich promptów planujących; pilnuje go test migawkowy. */
object PlanningPriorities {
    const val HEADER = "HIERARCHIA PRIORYTETÓW"
    const val NO_MICRO_OPTIMIZATION = "ZAKAZ optymalizacji mikroelementów"

    const val TEXT = "HIERARCHIA PRIORYTETÓW (od najważniejszego): 1) cel kalorii, 2) białko, potem tłuszcz i węglowodany w zakresach, " +
        "3) wykluczenia, preferencje i prostota (3–6 składników, do 30 minut, polskie sklepy), 4) błonnik i woda, 5) mikroelementy WYŁĄCZNIE jako miękka podpowiedź — nigdy cel ani warunek. " +
        "ZAKAZ optymalizacji mikroelementów: nie pokrywaj norm mikro, nie uzupełniaj niedoborów, nie dobieraj składników ze względu na mikroelementy i nie zmieniaj przez nie kalorii, makro ani reszty posiłku. " +
        "Żadnych suplementów (wyjątek: opcjonalna kreatyna). Nie proponuj wątróbki, podrobów ani egzotycznych składników."
}
