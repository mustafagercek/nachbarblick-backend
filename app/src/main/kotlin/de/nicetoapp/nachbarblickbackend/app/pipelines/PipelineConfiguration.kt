package de.nicetoapp.nachbarblickbackend.app.pipelines

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcImportRunLog
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcSourceStore
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildStep
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildTables
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.DownloadRaw
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

/**
 * One data set on its way from the source to the finished tables. Each has its own file in this folder. For a new one add a file with a
 * [Pipeline] bean, it is then found by itself.
 *
 * [downloads]: into the schema raw, as it is. [tables]: made from there. Empty for places, they have their assembly lines.
 */
class Pipeline(val downloads: List<DownloadRaw>, val tables: List<BuildStep> = emptyList())

/** What all pipelines share. They run in the order of their @Order */
@Configuration
class PipelineConfiguration {
    @Bean
    fun rawStore(jdbc: JdbcTemplate, transaction: TransactionTemplate) = JdbcRawStore(jdbc, transaction)

    @Bean
    fun runImports(pipelines: List<Pipeline>, jdbc: JdbcClient) =
        RunImports(pipelines.flatMap { it.downloads }, JdbcSourceStore(jdbc), JdbcImportRunLog(jdbc, "download"))

    @Bean
    fun buildTables(pipelines: List<Pipeline>, raw: JdbcRawStore, jdbc: JdbcClient) =
        BuildTables(pipelines.flatMap { it.tables }, raw, JdbcSourceStore(jdbc), JdbcImportRunLog(jdbc, "build"))
}

/** Shows a step of a pipeline below the name of its data set */
internal fun logStep(text: String) = LoggerFactory.getLogger("import").info("  {}", text)
