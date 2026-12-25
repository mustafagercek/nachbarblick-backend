package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.pipelines.shared.BuildStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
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
