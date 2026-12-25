package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.pipelines.areas.JdbcAreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.shared.BuildStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

/**
 * ```
 * Marktstammdatenregister -> raw.mastr_wind_turbines    -> only large ones, known municipality,  -> energy_projects, wind_turbines
 *                         -> raw.mastr_solar_parks         location not too far away from it,    -> energy_projects, solar_parks
 *                         -> raw.mastr_battery_storages    group into projects                   -> energy_projects, battery_storages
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
                BuildStep(wind.table, BuildWindTurbines(MASTR, { wind.interpret(raw.read(wind.table)) }, distances, windProjectStore(jdbc, transaction))),
                BuildStep(solar.table, BuildSolarParks(MASTR, { solar.interpret(raw.read(solar.table)) }, distances, solarProjectStore(jdbc, transaction))),
                BuildStep(storage.table, BuildBatteryStorages(MASTR, { storage.interpret(raw.read(storage.table)) }, distances, storageProjectStore(jdbc, transaction))),
            ),
        )
    }
}
