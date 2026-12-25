package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DESTATIS_CHANGES
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DestatisChanges
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.MunicipalityChange
import de.nicetoapp.nachbarblickbackend.pipelines.population.database.JdbcPopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.database.PopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.population.sources.Vg250Population
import de.nicetoapp.nachbarblickbackend.pipelines.population.sources.Vg250PopulationSource
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.AddFormerMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.CompleteYears
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.CountPerYear
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.LeaveOutFormerMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.PopulationHistory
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
 * BKG      -> raw.bkg_population                 -> interpret -> add former municipalities, leave out the rest, count per year -> population
 * Destatis -> raw.destatis_municipality_changes
 * ```
 */
@Configuration
class PopulationPipeline {
    @Bean
    @Order(2)
    fun population(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw("population", Vg250PopulationSource(Downloads()), raw)),
        tables = listOf(populationTable(raw, JdbcPopulationStore(jdbc, transaction))),
    )
}

internal fun populationTable(
    raw: RawStore, store: PopulationStore, interpreter: Interpreter<List<PopulationYear>> = Vg250Population, changes: Interpreter<List<MunicipalityChange>> = DestatisChanges,
) = TablePipeline
    .from("raw.bkg_population", "population", VG250_EW, raw, ::logStep)
    .needs("municipalities")
    .interpret(interpreter)
    .check(CompleteYears(store))
    .and("raw.destatis_municipality_changes", DESTATIS_CHANGES, changes, ::PopulationHistory)
    .build(AddFormerMunicipalities(store))
    .refine(LeaveOutFormerMunicipalities(store))
    .build(CountPerYear)
    .saveTo("population") { counts, fresh -> store.save(counts, fresh) }
