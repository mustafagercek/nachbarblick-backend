package de.nicetoapp.nachbarblickbackend.pipelines.places

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CheckSteps
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefineAmenities
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementPlan
import de.nicetoapp.nachbarblickbackend.pipelines.places.database.JdbcIntake
import de.nicetoapp.nachbarblickbackend.pipelines.places.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.AmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.CHARGING_REGISTER
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.ChargingStationSource
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.HOSPITAL_ATLAS
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.HospitalSource
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OSM
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OsmAmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OsmRegion
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNested
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path
import java.time.Duration

/**
 * ```
 * OpenStreetMap       -> raw.osm_places            -> one assembly line for each kind: -> amenities, schools, doctors
 * Ladesäulenregister  -> raw.bnetza_charging_units    intake, clean, enrich, resolve,  -> charging_stations
 * Bundes-Klinik-Atlas -> raw.klinikatlas_hospitals    corrections by hand              -> hospitals
 * ```
 * The finished tables are views on the intake and the findings of the steps, see R__refined.sql.
 */
@Configuration
class PlacesPipeline {
    private val downloads = Downloads()

    @Bean
    fun osmSource(@Value("\${nachbarblick.osm.region}") region: OsmRegion) = OsmAmenitySource(Downloads(readTimeout = Duration.ofHours(1)), region)

    @Bean
    fun chargingStationSource() = ChargingStationSource(downloads)

    @Bean
    fun hospitalSource() = HospitalSource(downloads)

    @Bean
    @Order(4)
    fun places(osm: OsmAmenitySource, chargingStations: ChargingStationSource, hospitals: HospitalSource, raw: JdbcRawStore) = Pipeline(
        downloads = listOf(DownloadRaw(PLACES_OSM, osm, raw), DownloadRaw(PLACES_CHARGING, chargingStations, raw), DownloadRaw(PLACES_HOSPITALS, hospitals, raw)),
    )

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

private const val PLACES_OSM = "amenities"
private const val PLACES_CHARGING = "charging_stations"
private const val PLACES_HOSPITALS = "hospitals"

/** The downloads that places are made from */
val PLACES = setOf(PLACES_OSM, PLACES_CHARGING, PLACES_HOSPITALS)
