package de.nicetoapp.nachbarblickbackend.app.pipelines

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.adapters.database.areas.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.adapters.refining.areas.SetLabelPoints
import de.nicetoapp.nachbarblickbackend.adapters.refining.areas.SimplifyBoundaries
import de.nicetoapp.nachbarblickbackend.adapters.sources.areas.Vg250AreaSource
import de.nicetoapp.nachbarblickbackend.adapters.sources.areas.Vg250Areas
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.usecases.areas.EnoughMunicipalities
import de.nicetoapp.nachbarblickbackend.domain.usecases.areas.initialStatus
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.AREAS
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildStep
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.DownloadRaw
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.TablePipeline
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

/**
 * ```
 * BKG -> raw.bkg_areas -> interpret -> simplify boundaries -> label points -> districts, municipalities
 * ```
 * Comes first, all other data refers to it.
 */
@Configuration
class AreasPipeline {
    private val source = Vg250AreaSource(Downloads())

    @Bean
    @Order(1)
    fun areas(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw(AREAS, source, raw)),
        tables = listOf(BuildStep(tables(raw, JdbcAreaStore(jdbc, transaction)))),
    )

    private fun tables(raw: JdbcRawStore, store: JdbcAreaStore) = TablePipeline
        .from("raw.bkg_areas", AREAS, source.source, raw, ::logStep)
        .interpret(Vg250Areas)
        .refine(SimplifyBoundaries, SetLabelPoints)
        .check(EnoughMunicipalities(store))
        .saveTo("districts", "municipalities") { store.save(it, source.source, ::initialStatus) }
}
