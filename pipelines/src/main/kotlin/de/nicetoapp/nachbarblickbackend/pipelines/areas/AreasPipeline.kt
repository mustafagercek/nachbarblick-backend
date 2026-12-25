package de.nicetoapp.nachbarblickbackend.pipelines.areas

import de.nicetoapp.nachbarblickbackend.pipelines.shared.AREAS
import de.nicetoapp.nachbarblickbackend.pipelines.shared.BuildStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.DownloadRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.TablePipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.logStep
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
