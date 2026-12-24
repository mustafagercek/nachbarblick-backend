package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcAmenityStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcAreaDistances
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcImportRunLog
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcPopulationStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcSourceStore
import de.nicetoapp.nachbarblickbackend.adapters.database.solarProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.database.storageProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.database.windProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.sources.MASTR
import de.nicetoapp.nachbarblickbackend.adapters.sources.MastrBatteryStorages
import de.nicetoapp.nachbarblickbackend.adapters.sources.MastrSolarParks
import de.nicetoapp.nachbarblickbackend.adapters.sources.MastrWindTurbines
import de.nicetoapp.nachbarblickbackend.adapters.sources.CHARGING_REGISTER
import de.nicetoapp.nachbarblickbackend.adapters.sources.ChargingStationSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.HOSPITAL_ATLAS
import de.nicetoapp.nachbarblickbackend.adapters.sources.HospitalSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.OSM
import de.nicetoapp.nachbarblickbackend.adapters.sources.OsmAmenitySource
import de.nicetoapp.nachbarblickbackend.adapters.sources.OsmRegion
import de.nicetoapp.nachbarblickbackend.adapters.sources.VG250_EW
import de.nicetoapp.nachbarblickbackend.adapters.sources.Vg250AreaSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.Vg250PopulationSource
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportAreas
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportBatteryStorages
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportPopulation
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportSolarParks
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportWindTurbines
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

/** A new data set needs one more [Importer] bean here */
@Configuration
class ImportConfiguration {
    private val mastrDownloads = Downloads(readTimeout = Duration.ofSeconds(60))

    @Bean
    fun downloads() = Downloads()

    @Bean
    fun importAreas(downloads: Downloads, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        ImportAreas(VG250_EW, Vg250AreaSource(downloads), JdbcAreaStore(jdbc, transaction))

    @Bean
    fun importPopulation(downloads: Downloads, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        ImportPopulation(VG250_EW, Vg250PopulationSource(downloads), JdbcPopulationStore(jdbc, transaction))

    @Bean
    fun areaDistances(jdbc: JdbcClient) = JdbcAreaDistances(jdbc)

    @Bean
    fun importWindTurbines(distances: JdbcAreaDistances, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        ImportWindTurbines(MASTR, MastrWindTurbines(mastrDownloads), distances, windProjectStore(jdbc, transaction))

    @Bean
    fun importSolarParks(distances: JdbcAreaDistances, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        ImportSolarParks(MASTR, MastrSolarParks(mastrDownloads), distances, solarProjectStore(jdbc, transaction))

    @Bean
    fun importBatteryStorages(distances: JdbcAreaDistances, jdbc: JdbcTemplate, transaction: TransactionTemplate) =
        ImportBatteryStorages(MASTR, MastrBatteryStorages(mastrDownloads), distances, storageProjectStore(jdbc, transaction))

    @Bean
    fun importAmenities(
        @Value("\${nachbarblick.osm.region}") region: OsmRegion, jdbc: JdbcTemplate, transaction: TransactionTemplate,
    ) = ImportAmenities(
        "amenities", OSM, OsmAmenitySource(Downloads(readTimeout = Duration.ofHours(1)), region), JdbcAmenityStore(jdbc, transaction),
    )

    @Bean
    fun importChargingStations(jdbc: JdbcTemplate, transaction: TransactionTemplate) = ImportAmenities(
        "charging_stations", CHARGING_REGISTER, ChargingStationSource(Downloads()), JdbcAmenityStore(jdbc, transaction),
    )

    @Bean
    fun importHospitals(jdbc: JdbcTemplate, transaction: TransactionTemplate) = ImportAmenities(
        "hospitals", HOSPITAL_ATLAS, HospitalSource(Downloads()), JdbcAmenityStore(jdbc, transaction),
    )

    @Bean
    fun runImports(importers: List<Importer>, jdbc: JdbcClient) =
        RunImports(importers, JdbcSourceStore(jdbc), JdbcImportRunLog(jdbc))
}
