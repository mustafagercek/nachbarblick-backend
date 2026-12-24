package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.ports.ImportRunLog
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.SourceStore

sealed interface ImportOutcome {
    val importer: String

    data class Ok(override val importer: String, val result: ImportResult) : ImportOutcome
    data class Failed(override val importer: String, val error: Exception) : ImportOutcome
}

/** Is told about each importer right when it starts and ends */
interface ImportListener {
    fun started(importer: String, number: Int, total: Int) {}
    fun finished(outcome: ImportOutcome, number: Int, total: Int) {}
}

/** Runs importers one after the other. If one fails, the others still run */
class RunImports(
    importers: List<Importer>,
    private val sources: SourceStore,
    private val log: ImportRunLog,
) {
    // All other data refers to areas
    private val importers = importers.sortedByDescending { it.name == ImportAreas.NAME }

    /** [only]: names of the importers to run, empty = all. [fresh]: delete their data first, needs [only] */
    fun run(only: Set<String> = emptySet(), fresh: Boolean = false, listener: ImportListener = object : ImportListener {}): List<ImportOutcome> {
        val unknown = only - importers.map { it.name }.toSet()
        require(unknown.isEmpty()) { "Unknown: ${unknown.joinToString()}. There are: ${importers.joinToString { it.name }}" }
        val chosen = importers.filter { only.isEmpty() || it.name in only }
        if (fresh) {
            require(only.isNotEmpty()) { "Name the importers that should start fresh" }
            val blocked = chosen.filterNot { it.canStartFresh }
            require(blocked.isEmpty()) { "Other data refers to ${blocked.joinToString { it.name }}, use scripts/reset-db.sh" }
        }
        return chosen.mapIndexed { index, importer ->
            listener.started(importer.name, index + 1, chosen.size)
            runOne(importer, fresh).also { listener.finished(it, index + 1, chosen.size) }
        }
    }

    private fun runOne(importer: Importer, fresh: Boolean): ImportOutcome {
        sources.save(importer.source)
        val runId = log.start(importer.name, importer.source)
        return try {
            val result = importer.run(fresh)
            log.finish(runId, result)
            ImportOutcome.Ok(importer.name, result)
        } catch (error: Exception) {
            log.fail(runId, error.message ?: error.javaClass.simpleName)
            ImportOutcome.Failed(importer.name, error)
        }
    }
}
