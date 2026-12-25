package de.nicetoapp.nachbarblickbackend.pipelines.schools

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OSM
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNested
import de.nicetoapp.nachbarblickbackend.pipelines.schools.sources.KultusSchoolSource
import de.nicetoapp.nachbarblickbackend.pipelines.schools.sources.officialSchools
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.SchoolTypeFromOfficialList
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order

/**
 * ```
 * OpenStreetMap       -> raw.osm_places     -> intake, clean, enrich, resolve, corrections by hand -> schools
 * Kultusministerium   -> raw.kultus_schools ----------^ knows the types of many schools in Baden-Württemberg
 * ```
 * OpenStreetMap is downloaded in PlacesPipeline, because all other places come from there too.
 */
@Configuration
class SchoolPipeline {
    private val officialList = KultusSchoolSource(Downloads())

    @Bean
    @Order(5)
    fun schools(raw: JdbcRawStore) = Pipeline(downloads = listOf(DownloadRaw(OFFICIAL_SCHOOLS, officialList, raw)))

    /** Of the methods for a column the strongest comes first, scripts/public/check-steps.sh shows how often each one is right */
    @Bean
    fun schoolLine(raw: JdbcRawStore) = AssemblyLine(AmenityKind.SCHOOL)
        .intake(OSM)
        .clean(HideNoRealSchools())
        .enrich(
            RefinedField.SCHOOL_TYPES,
            WhatTheSourceSays,
            SchoolTypeFromName(),
            SchoolTypeFromOfficialList(officialList.source) { officialSchools(raw.read(officialList.table)) },
            SchoolTypeFromWebAddress(),
        )
        .enrich(RefinedField.IS_PRIVATE, WhatTheSourceSays, SchoolIsPrivateFromName())
        .resolve(MergeNested(), MergeNearby(), HideSchoolBuildings())
}

const val OFFICIAL_SCHOOLS = "official_schools"
