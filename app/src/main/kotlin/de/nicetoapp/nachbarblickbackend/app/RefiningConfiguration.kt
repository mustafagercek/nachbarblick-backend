package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.adapters.refining.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.ColumnPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.MergeNearby
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.MergeNested
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefineAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefinementPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.WhatTheSourceSays
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path

@Configuration
class RefiningConfiguration {
    @Bean
    fun refineAmenities(plan: RefinementPlan, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        RefineAmenities(plan.steps, JdbcRefinementStore(jdbc, transaction))

    @Bean
    fun refinementPlan(@Value("\${nachbarblick.corrections-file}") corrections: Path) = RefinementPlan(
        filter = listOf(HideNoRealSchools()),
        // The strongest first. scripts/check-steps.sh shows how often each one is right
        columns = listOf(
            ColumnPlan(AmenityKind.SCHOOL, RefinedField.SCHOOL_TYPES, listOf(WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress())),
            ColumnPlan(AmenityKind.SCHOOL, RefinedField.IS_PRIVATE, listOf(WhatTheSourceSays, SchoolIsPrivateFromName())),
        ),
        merge = listOf(
            MergeNested(listOf(AmenityKind.SCHOOL, AmenityKind.CHILDCARE, AmenityKind.SENIOR_HOME, AmenityKind.SWIMMING_POOL)),
            // Not for sources with one entry per place, there the same name twice is on purpose
            MergeNearby(AmenityKind.entries - setOf(AmenityKind.CHARGING_STATION, AmenityKind.HOSPITAL)),
            HideSchoolBuildings(),
        ),
        corrections = listOf(CorrectionsFromFile(corrections)),
    )
}
