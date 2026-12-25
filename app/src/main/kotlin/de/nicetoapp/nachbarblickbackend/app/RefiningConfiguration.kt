package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.adapters.refining.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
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
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.TablePlan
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
    fun refineAmenities(plan: RefinementPlan, jdbc: JdbcTemplate, transaction: TransactionTemplate) = RefineAmenities(plan, JdbcRefinementStore(jdbc, transaction))

    @Bean
    fun checkSteps(plan: RefinementPlan, jdbc: JdbcTemplate, transaction: TransactionTemplate) = CheckSteps(plan, JdbcRefinementStore(jdbc, transaction))

    /**
     * What happens to each kind of place. Of the methods for a column the strongest comes first, scripts/check-steps.sh shows how
     * often each one is right. To refine another kind, give it its own entry here.
     */
    @Bean
    fun refinementPlan(@Value("\${nachbarblick.corrections-file}") corrections: Path): RefinementPlan {
        val tables = listOf(
            TablePlan(
                AmenityKind.SCHOOL,
                filter = listOf(HideNoRealSchools()),
                columns = listOf(
                    ColumnPlan(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress()),
                    ColumnPlan(RefinedField.IS_PRIVATE, WhatTheSourceSays, SchoolIsPrivateFromName()),
                ),
                merge = listOf(MergeNested(), MergeNearby(), HideSchoolBuildings()),
            ),
            TablePlan(AmenityKind.CHILDCARE, merge = listOf(MergeNested(), MergeNearby())),
            TablePlan(AmenityKind.SENIOR_HOME, merge = listOf(MergeNested(), MergeNearby())),
            TablePlan(AmenityKind.SWIMMING_POOL, merge = listOf(MergeNested(), MergeNearby())),
            // Their sources have one entry per place, there the same name twice is on purpose
            TablePlan(AmenityKind.CHARGING_STATION),
            TablePlan(AmenityKind.HOSPITAL),
        )
        val others = (AmenityKind.entries - tables.map { it.kind }.toSet()).map { TablePlan(it, merge = listOf(MergeNearby())) }
        return RefinementPlan(tables + others, listOf(CorrectionsFromFile(corrections)))
    }
}
