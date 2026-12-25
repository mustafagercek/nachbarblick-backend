package de.nicetoapp.nachbarblickbackend.app.pipelines

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.adapters.database.population.JdbcPopulationStore
import de.nicetoapp.nachbarblickbackend.adapters.sources.population.Vg250PopulationSource
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildStep
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.DownloadRaw
import de.nicetoapp.nachbarblickbackend.domain.usecases.population.BuildPopulation
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

/**
 * ```
 * BKG -> raw.bkg_population -> interpret, leave out former municipalities -> population
 * ```
 */
@Configuration
class PopulationPipeline {
    private val source = Vg250PopulationSource(Downloads())

    @Bean
    @Order(2)
    fun population(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw("population", source, raw)),
        tables = listOf(
            BuildStep(source.table, BuildPopulation(source.source, { source.interpret(raw.read(source.table)) }, JdbcPopulationStore(jdbc, transaction))),
        ),
    )
}
