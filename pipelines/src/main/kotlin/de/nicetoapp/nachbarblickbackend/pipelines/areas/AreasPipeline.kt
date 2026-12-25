package de.nicetoapp.nachbarblickbackend.pipelines.areas

import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.initialStatus
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DestatisChangeSource
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.Vg250AreaSource
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.Vg250Areas
import de.nicetoapp.nachbarblickbackend.pipelines.areas.steps.EnoughMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.areas.steps.SetLabelPoints
import de.nicetoapp.nachbarblickbackend.pipelines.areas.steps.SimplifyBoundaries
import de.nicetoapp.nachbarblickbackend.pipelines.shared.AREAS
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
 * Comes first, all other data refers to it. Also downloads raw.destatis_municipality_changes: who belongs to whom today. The other pipelines need it
 * for entries with the key of a former municipality.
 */
@Configuration
class AreasPipeline {
    private val downloads = Downloads()
    private val source = Vg250AreaSource(downloads)

    @Bean
    @Order(1)
    fun areas(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw(AREAS, source, raw), DownloadRaw("municipality_changes", DestatisChangeSource(downloads), raw)),
        tables = listOf(tables(raw, JdbcAreaStore(jdbc, transaction))),
    )

    private fun tables(raw: JdbcRawStore, store: JdbcAreaStore) = TablePipeline
        .from("raw.bkg_areas", AREAS, source.source, raw, ::logStep)
        .interpret(Vg250Areas)
        .refine(SimplifyBoundaries, SetLabelPoints)
        .check(EnoughMunicipalities(store))
        .saveTo("districts", "municipalities", canStartFresh = false) { areas, _ -> store.save(areas, ::initialStatus) }
}
