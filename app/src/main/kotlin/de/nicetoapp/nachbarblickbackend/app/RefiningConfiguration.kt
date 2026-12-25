package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.places.JdbcIntake
import de.nicetoapp.nachbarblickbackend.adapters.database.places.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.CHARGING_REGISTER
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.HOSPITAL_ATLAS
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.OSM
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.AssemblyLine
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.CheckSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.RefineAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.RefinementPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.enrichment.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.enrichment.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.resolution.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.resolution.MergeNested
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path

@Configuration
class RefiningConfiguration {
    /** The intake uses all sources of places there are */
    @Bean
    fun refinementStore(jdbc: JdbcTemplate, transaction: TransactionTemplate, sources: List<AmenitySource>) =
        JdbcRefinementStore(jdbc, transaction, JdbcIntake(jdbc, transaction, sources))

    @Bean
    fun refineAmenities(plan: RefinementPlan, store: JdbcRefinementStore) = RefineAmenities(plan, store)

    @Bean
    fun checkSteps(plan: RefinementPlan, store: JdbcRefinementStore) = CheckSteps(plan, store)

    /**
     * One assembly line for each kind of place. Of the methods for a column the strongest comes first, scripts/public/check-steps.sh shows
     * how often each one is right. To refine another kind, give it its own line here.
     */
    @Bean
    fun refinementPlan(@Value("\${nachbarblick.corrections-file}") corrections: Path): RefinementPlan {
        val lines = listOf(
            AssemblyLine(AmenityKind.SCHOOL)
                .intake(OSM)
                .clean(HideNoRealSchools())
                .enrich(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress())
                .enrich(RefinedField.IS_PRIVATE, WhatTheSourceSays, SchoolIsPrivateFromName())
                .resolve(MergeNested(), MergeNearby(), HideSchoolBuildings()),
            AssemblyLine(AmenityKind.CHILDCARE).intake(OSM).resolve(MergeNested(), MergeNearby()),
            AssemblyLine(AmenityKind.SENIOR_HOME).intake(OSM).resolve(MergeNested(), MergeNearby()),
            AssemblyLine(AmenityKind.SWIMMING_POOL).intake(OSM).resolve(MergeNested(), MergeNearby()),
            // Their sources have one entry per place, there the same name twice is on purpose
            AssemblyLine(AmenityKind.CHARGING_STATION).intake(CHARGING_REGISTER),
            AssemblyLine(AmenityKind.HOSPITAL).intake(HOSPITAL_ATLAS),
        )
        val others = (AmenityKind.entries - lines.map { it.kind }.toSet()).map { AssemblyLine(it).intake(OSM).resolve(MergeNearby()) }
        return RefinementPlan(lines + others, listOf(CorrectionsFromFile(corrections)))
    }
}
