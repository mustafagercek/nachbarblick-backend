package de.nicetoapp.nachbarblickbackend.app.pipelines

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.adapters.database.areas.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.adapters.sources.areas.Vg250AreaSource
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.usecases.areas.BuildAreas
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildStep
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.DownloadRaw
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

/**
 * ```
 * BKG -> raw.bkg_areas -> interpret, simplify the boundaries -> districts, municipalities
 * ```
 * Comes first, all other data refers to it.
 */
@Configuration
class AreasPipeline {
    private val source = Vg250AreaSource(Downloads())

    @Bean
    @Order(1)
    fun areas(raw: JdbcRawStore, jdbc: JdbcTemplate, transaction: TransactionTemplate) = Pipeline(
        downloads = listOf(DownloadRaw(BuildAreas.NAME, source, raw)),
        tables = listOf(
            BuildStep(source.table, BuildAreas(source.source, { source.interpret(raw.read(source.table)) }, JdbcAreaStore(jdbc, transaction))),
        ),
    )
}
