package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.areas.JdbcAreaDistances
import de.nicetoapp.nachbarblickbackend.adapters.database.areas.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcImportRunLog
import de.nicetoapp.nachbarblickbackend.adapters.database.population.JdbcPopulationStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcSourceStore
import de.nicetoapp.nachbarblickbackend.adapters.database.energy.solarProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.database.energy.storageProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.database.energy.windProjectStore
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.ChargingStationSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.HospitalSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.energy.MASTR
import de.nicetoapp.nachbarblickbackend.adapters.sources.energy.MastrBatteryStorages
import de.nicetoapp.nachbarblickbackend.adapters.sources.energy.MastrSolarParks
import de.nicetoapp.nachbarblickbackend.adapters.sources.energy.MastrWindTurbines
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.OsmAmenitySource
import de.nicetoapp.nachbarblickbackend.adapters.sources.places.OsmRegion
import de.nicetoapp.nachbarblickbackend.adapters.sources.VG250_EW
import de.nicetoapp.nachbarblickbackend.adapters.sources.areas.Vg250AreaSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.population.Vg250PopulationSource
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.ports.RawSource
import de.nicetoapp.nachbarblickbackend.domain.usecases.areas.BuildAreas
import de.nicetoapp.nachbarblickbackend.domain.usecases.energy.BuildBatteryStorages
import de.nicetoapp.nachbarblickbackend.domain.usecases.population.BuildPopulation
import de.nicetoapp.nachbarblickbackend.domain.usecases.energy.BuildSolarParks
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildStep
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildTables
import de.nicetoapp.nachbarblickbackend.domain.usecases.energy.BuildWindTurbines
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.DownloadRaw
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

/**
 * Every data set is first downloaded into the schema raw, as it is. The finished tables are made from there: areas, population and energy
 * by [BuildTables], places by the assembly lines in [RefiningConfiguration]. A new source needs one more [DownloadRaw] here.
 */
@Configuration
class ImportConfiguration {
    private val downloads = Downloads()
    private val mastrDownloads = Downloads(readTimeout = Duration.ofSeconds(60))
    private val areas = Vg250AreaSource(downloads)
    private val population = Vg250PopulationSource(downloads)
    private val windTurbines = MastrWindTurbines(mastrDownloads)
    private val solarParks = MastrSolarParks(mastrDownloads)
    private val batteryStorages = MastrBatteryStorages(mastrDownloads)

    @Bean
    fun rawStore(jdbc: JdbcTemplate, transaction: TransactionTemplate) = JdbcRawStore(jdbc, transaction)

    @Bean
    fun osmSource(@Value("\${nachbarblick.osm.region}") region: OsmRegion) = OsmAmenitySource(Downloads(readTimeout = Duration.ofHours(1)), region)

    @Bean
    fun chargingStationSource() = ChargingStationSource(downloads)

    @Bean
    fun hospitalSource() = HospitalSource(downloads)

    @Bean
    fun runImports(osm: OsmAmenitySource, chargingStations: ChargingStationSource, hospitals: HospitalSource, raw: JdbcRawStore, jdbc: JdbcClient) = RunImports(
        listOf(
            DownloadRaw("areas", areas, raw),
            DownloadRaw("population", population, raw),
            DownloadRaw("wind_turbines", windTurbines, raw),
            DownloadRaw("solar_parks", solarParks, raw),
            DownloadRaw("battery_storages", batteryStorages, raw),
            DownloadRaw(PLACES_OSM, osm, raw),
            DownloadRaw(PLACES_CHARGING, chargingStations, raw),
            DownloadRaw(PLACES_HOSPITALS, hospitals, raw),
        ),
        JdbcSourceStore(jdbc), JdbcImportRunLog(jdbc, "download"),
    )

    @Bean
    fun buildTables(raw: JdbcRawStore, jdbc: JdbcTemplate, client: JdbcClient, transaction: TransactionTemplate): BuildTables {
        val distances = JdbcAreaDistances(client)
        fun <T> from(source: RawSource, interpret: (List<RawRecord>) -> T): T = interpret(raw.read(source.table))
        return BuildTables(
            listOf(
                BuildStep(areas.table, BuildAreas(VG250_EW, { from(areas, areas::interpret) }, JdbcAreaStore(jdbc, transaction))),
                BuildStep(population.table, BuildPopulation(VG250_EW, { from(population, population::interpret) }, JdbcPopulationStore(jdbc, transaction))),
                BuildStep(windTurbines.table, BuildWindTurbines(MASTR, { from(windTurbines, windTurbines::interpret) }, distances, windProjectStore(jdbc, transaction))),
                BuildStep(solarParks.table, BuildSolarParks(MASTR, { from(solarParks, solarParks::interpret) }, distances, solarProjectStore(jdbc, transaction))),
                BuildStep(batteryStorages.table, BuildBatteryStorages(MASTR, { from(batteryStorages, batteryStorages::interpret) }, distances, storageProjectStore(jdbc, transaction))),
            ),
            raw, JdbcSourceStore(client), JdbcImportRunLog(client, "build"),
        )
    }
}

private const val PLACES_OSM = "amenities"
private const val PLACES_CHARGING = "charging_stations"
private const val PLACES_HOSPITALS = "hospitals"

/** The downloads that places are made from */
internal val PLACES = setOf(PLACES_OSM, PLACES_CHARGING, PLACES_HOSPITALS)
