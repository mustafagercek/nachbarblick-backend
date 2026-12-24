package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.adapters.refining.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.MergeNearby
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.MergeNested
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefineAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.SchoolTypeFromWebsite
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path

@Configuration
class RefiningConfiguration {
    @Bean
    fun refineAmenities(
        @Value("\${nachbarblick.corrections-file}") corrections: Path, jdbc: JdbcTemplate, transaction: TransactionTemplate,
    ) = RefineAmenities(steps(corrections), JdbcRefinementStore(jdbc, transaction))

    @Bean
    fun checkSteps(
        @Value("\${nachbarblick.corrections-file}") corrections: Path, jdbc: JdbcTemplate, transaction: TransactionTemplate,
    ) = CheckSteps(steps(corrections), JdbcRefinementStore(jdbc, transaction))

    /** In this order, later ones win */
    private fun steps(corrections: Path) = listOf(
        HideNoRealSchools(),
        SchoolTypeFromName(),
        SchoolTypeFromWebsite(),
        MergeNested(listOf(AmenityKind.SCHOOL, AmenityKind.CHILDCARE, AmenityKind.SENIOR_HOME, AmenityKind.SWIMMING_POOL)),
        // Not for sources with one entry per place, there the same name twice is on purpose
        MergeNearby(AmenityKind.entries - setOf(AmenityKind.CHARGING_STATION, AmenityKind.HOSPITAL)),
        HideSchoolBuildings(),
        CorrectionsFromFile(corrections),
    )
}
