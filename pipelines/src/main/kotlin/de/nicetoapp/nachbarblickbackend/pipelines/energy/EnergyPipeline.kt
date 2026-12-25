package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.AreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.JdbcAreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DESTATIS_CHANGES
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DestatisChanges
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.MunicipalityChange
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.EnergyProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.solarProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.storageProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.windProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.WindDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MASTR
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrBatteryStorages
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrSolarParks
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrWindTurbines
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.DropUnknownMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.EnoughProjects
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.GroupIntoBatterySites
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.GroupIntoSolarParks
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.GroupIntoWindParks
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.MoveToTodaysMunicipality
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.OnlyLargePlants
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.PlantsAndChanges
import de.nicetoapp.nachbarblickbackend.pipelines.energy.steps.RemoveWrongLocations
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.TablePipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.logStep
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

/**
 * ```
 * Marktstammdatenregister -> raw.mastr_wind_turbines    -> only large plants, move to today's municipality, -> energy_projects, wind_turbines
 *                         -> raw.mastr_solar_parks         drop unknown municipalities,                  -> energy_projects, solar_parks
 *                         -> raw.mastr_battery_storages    remove wrong locations, group into projects   -> energy_projects, battery_storages
 * Destatis                -> raw.destatis_municipality_changes (for today's municipality)
 * ```
 */
@Configuration
class EnergyPipeline {
    private val downloads = Downloads(readTimeout = Duration.ofSeconds(60))
    private val wind = MastrWindTurbines(downloads)
    private val solar = MastrSolarParks(downloads)
    private val storage = MastrBatteryStorages(downloads)

    @Bean
    @Order(3)
    fun energy(raw: JdbcRawStore, jdbc: JdbcTemplate, client: JdbcClient, transaction: TransactionTemplate): Pipeline {
        val distances = JdbcAreaDistances(client)
        return Pipeline(
            downloads = listOf(DownloadRaw("wind_turbines", wind, raw), DownloadRaw("solar_parks", solar, raw), DownloadRaw("battery_storages", storage, raw)),
            tables = listOf(
                windTurbinesTable(raw, wind, distances, windProjectStore(jdbc, transaction)),
                solarParksTable(raw, solar, distances, solarProjectStore(jdbc, transaction)),
                batteryStoragesTable(raw, storage, distances, storageProjectStore(jdbc, transaction)),
            ),
        )
    }
}

/** On land. Those at sea have no municipality */
internal fun windTurbinesTable(
    raw: RawStore, interpreter: Interpreter<RegisterExtract<WindDetails>>, distances: AreaDistances, store: EnergyProjectStore<WindDetails>,
    changes: Interpreter<List<MunicipalityChange>> = DestatisChanges,
) = TablePipeline
    .from("raw.mastr_wind_turbines", "wind_turbines", MASTR, raw, ::logStep)
    .needs("municipalities")
    .interpret(interpreter)
    .refine(OnlyLargePlants { 0.1 })
    .and("raw.destatis_municipality_changes", DESTATIS_CHANGES, changes, ::PlantsAndChanges)
    .build(MoveToTodaysMunicipality(distances))
    .refine(DropUnknownMunicipalities(distances), RemoveWrongLocations(distances))
    .build(GroupIntoWindParks)
    .check(EnoughProjects(store))
    .saveTo("energy_projects", "wind_turbines") { projects, fresh -> store.save(projects, MASTR, fresh) }

/** On open land, and only very large ones on roofs */
internal fun solarParksTable(
    raw: RawStore, interpreter: Interpreter<RegisterExtract<SolarDetails>>, distances: AreaDistances, store: EnergyProjectStore<SolarDetails>,
    changes: Interpreter<List<MunicipalityChange>> = DestatisChanges,
) = TablePipeline
    .from("raw.mastr_solar_parks", "solar_parks", MASTR, raw, ::logStep)
    .needs("municipalities")
    .interpret(interpreter)
    .refine(
        OnlyLargePlants {
            when (it.kind) {
                SolarKind.OPEN_LAND -> 0.1
                SolarKind.ROOF -> 1.0
            }
        },
    )
    .and("raw.destatis_municipality_changes", DESTATIS_CHANGES, changes, ::PlantsAndChanges)
    .build(MoveToTodaysMunicipality(distances))
    .refine(DropUnknownMunicipalities(distances), RemoveWrongLocations(distances))
    .build(GroupIntoSolarParks)
    .check(EnoughProjects(store))
    .saveTo("energy_projects", "solar_parks") { projects, fresh -> store.save(projects, MASTR, fresh) }

internal fun batteryStoragesTable(
    raw: RawStore, interpreter: Interpreter<RegisterExtract<StorageDetails>>, distances: AreaDistances, store: EnergyProjectStore<StorageDetails>,
    changes: Interpreter<List<MunicipalityChange>> = DestatisChanges,
) = TablePipeline
    .from("raw.mastr_battery_storages", "battery_storages", MASTR, raw, ::logStep)
    .needs("municipalities")
    .interpret(interpreter)
    .refine(OnlyLargePlants { 1.0 })
    .and("raw.destatis_municipality_changes", DESTATIS_CHANGES, changes, ::PlantsAndChanges)
    .build(MoveToTodaysMunicipality(distances))
    .refine(DropUnknownMunicipalities(distances), RemoveWrongLocations(distances))
    .build(GroupIntoBatterySites)
    .check(EnoughProjects(store))
    .saveTo("energy_projects", "battery_storages") { projects, fresh -> store.save(projects, MASTR, fresh) }
