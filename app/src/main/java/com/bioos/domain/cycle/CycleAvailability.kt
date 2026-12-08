package com.bioos.domain.cycle

import com.bioos.domain.profile.Sex

/** Śledzenie cyklu jest dostępne tylko dla płci „kobieta”; dla mężczyzny (i do czasu wyboru płci) jest ukryte i nieaktywne — bez ręcznego włączania. */
object CycleAvailability {
    fun availableFor(sex: Sex?): Boolean = sex == Sex.FEMALE
}
