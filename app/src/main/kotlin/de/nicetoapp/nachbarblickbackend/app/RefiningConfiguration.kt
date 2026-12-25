package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.adapters.refining.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.AssemblyLine
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.MergeNested
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefineAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefinementPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.WhatTheSourceSays
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path

@Configuration
class RefiningConfiguration {
    @Bean
    fun refineAmenities(plan: RefinementPlan, jdbc: JdbcTemplate, transaction: TransactionTemplate) = RefineAmenities(plan, JdbcRefinementStore(jdbc, transaction))

    @Bean
    fun checkSteps(plan: RefinementPlan, jdbc: JdbcTemplate, transaction: TransactionTemplate) = CheckSteps(plan, JdbcRefinementStore(jdbc, transaction))

    /**
     * One assembly line for each kind of place. Of the methods for a column the strongest comes first, scripts/check-steps.sh shows
     * how often each one is right. To refine another kind, give it its own line here.
     */
    @Bean
    fun refinementPlan(@Value("\${nachbarblick.corrections-file}") corrections: Path): RefinementPlan {
        val lines = listOf(
            AssemblyLine(AmenityKind.SCHOOL)
                .clean(HideNoRealSchools())
                .enrich(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress())
                .enrich(RefinedField.IS_PRIVATE, WhatTheSourceSays, SchoolIsPrivateFromName())
                .resolve(MergeNested(), MergeNearby(), HideSchoolBuildings()),
            AssemblyLine(AmenityKind.CHILDCARE).resolve(MergeNested(), MergeNearby()),
            AssemblyLine(AmenityKind.SENIOR_HOME).resolve(MergeNested(), MergeNearby()),
            AssemblyLine(AmenityKind.SWIMMING_POOL).resolve(MergeNested(), MergeNearby()),
            // Their sources have one entry per place, there the same name twice is on purpose
            AssemblyLine(AmenityKind.CHARGING_STATION),
            AssemblyLine(AmenityKind.HOSPITAL),
        )
        val others = (AmenityKind.entries - lines.map { it.kind }.toSet()).map { AssemblyLine(it).resolve(MergeNearby()) }
        return RefinementPlan(lines + others, listOf(CorrectionsFromFile(corrections)))
    }
}
