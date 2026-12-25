package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.ports.ImportRunLog
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore
import de.nicetoapp.nachbarblickbackend.domain.ports.SourceStore
import de.nicetoapp.nachbarblickbackend.domain.usecases.areas.BuildAreas

/** [table]: the raw table it is made from */
class BuildStep(val table: String, val importer: Importer)

/** Makes the finished tables for areas, population and energy from the schema raw. Downloads nothing. Places have their assembly lines */
class BuildTables(private val steps: List<BuildStep>, private val raw: RawStore, private val sources: SourceStore, private val log: ImportRunLog) {
    val names = steps.map { it.importer.name }.toSet()

    /** [only]: names, empty = all that have been downloaded */
    fun run(only: Set<String> = emptySet(), fresh: Boolean = false, listener: ImportListener = object : ImportListener {}): List<ImportOutcome> {
        val areas = steps.find { it.importer.name == BuildAreas.NAME }
        require(areas == null || raw.count(areas.table) > 0) { "Everything needs areas, and they are not downloaded yet. Run scripts/raw/import.sh areas first" }
        val ready = steps.map { it.importer }.zip(steps.map { raw.count(it.table) > 0 }).filter { it.second }.map { it.first }
        val missing = (only intersect names) - ready.map { it.name }.toSet()
        require(missing.isEmpty()) { "Not downloaded yet: ${missing.joinToString()}. Run scripts/raw/import.sh first" }
        return RunImports(ready, sources, log).run(only, fresh, listener)
    }
}
