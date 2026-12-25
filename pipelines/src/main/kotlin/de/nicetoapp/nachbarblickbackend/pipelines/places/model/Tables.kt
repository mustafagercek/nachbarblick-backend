package de.nicetoapp.nachbarblickbackend.pipelines.places.model

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind

/** Its finished table: SCHOOL -> schools, BAKERY -> bakeries. See R__places.sql */
val AmenityKind.table: String get() = name.lowercase().let {
    when {
        this == AmenityKind.CHILDCARE -> "childcare_centres"
        it.endsWith("y") -> it.dropLast(1) + "ies"
        else -> it + "s"
    }
}
