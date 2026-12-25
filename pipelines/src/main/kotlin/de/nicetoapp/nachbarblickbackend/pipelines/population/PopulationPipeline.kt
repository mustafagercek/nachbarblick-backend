package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.TablePipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.VG250_EW
import de.nicetoapp.nachbarblickbackend.pipelines.shared.logStep
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

/**
 * ```
 * BKG -> raw.bkg_population -> interpret -> leave out former municipalities -> count per year -> population
 * ```
 */
@Configuration
class PopulationPipeline {
    private val source = Vg250PopulationSource(Downloads())

    @Bean
    @Order(2)
    fun population(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw("population", source, raw)),
        tables = listOf(populationTable(raw, JdbcPopulationStore(jdbc, transaction))),
    )
}

internal fun populationTable(raw: RawStore, store: PopulationStore, interpreter: Interpreter<List<PopulationYear>> = Vg250Population) = TablePipeline
    .from("raw.bkg_population", "population", VG250_EW, raw, ::logStep)
    .needs("municipalities")
    .interpret(interpreter)
    .check(CompleteYears(store))
    .refine(LeaveOutFormerMunicipalities(store))
    .build(CountPerYear)
    .saveTo("population") { counts, fresh -> store.save(counts, VG250_EW, fresh) }
