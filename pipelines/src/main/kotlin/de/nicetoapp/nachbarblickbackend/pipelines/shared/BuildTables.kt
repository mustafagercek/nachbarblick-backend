package de.nicetoapp.nachbarblickbackend.pipelines.shared

/** Makes the finished tables for areas, population and energy from the schema raw. Downloads nothing. Places have their assembly lines */
class BuildTables(private val pipelines: List<TablePipeline<*>>, private val raw: RawStore, private val sources: SourceStore, private val log: ImportRunLog) {
    val names = pipelines.map { it.name }.toSet()

    /** [only]: names, empty = all that have been downloaded */
    fun run(only: Set<String> = emptySet(), fresh: Boolean = false, listener: ImportListener = object : ImportListener {}): List<ImportOutcome> {
        val ready = pipelines.filter { it.from.all { table -> raw.count(table) > 0 } }
        require(AREAS !in names || ready.any { it.name == AREAS }) { "Everything needs areas, and they are not downloaded yet. Run scripts/raw/import.sh areas first" }
        val missing = (only intersect names) - ready.map { it.name }.toSet()
        require(missing.isEmpty()) { "Not downloaded yet: ${missing.joinToString()}. Run scripts/raw/import.sh first" }
        // One of several inputs is there, so it is wanted
        (pipelines - ready.toSet()).filter { only.isEmpty() && it.from.any { table -> raw.count(table) > 0 } }.forEach {
            importLog.warn("WARNING {} is left out, not downloaded yet: {}. Run scripts/raw/import.sh first", it.name, it.from.filter { table -> raw.count(table) == 0 }.joinToString())
        }
        return RunImports(ready, sources, log).run(only, fresh, object : ImportListener by listener {
            override fun finished(outcome: ImportOutcome, number: Int, total: Int) {
                if (outcome is ImportOutcome.Ok) saveSources(pipelines.first { it.name == outcome.importer })
                listener.finished(outcome, number, total)
            }
        }).also {
            val unknown = sources.tablesWithoutSource()
            if (unknown.isNotEmpty()) importLog.warn("WARNING no source known for: {}. Is it missing in saveTo of its pipeline?", unknown.joinToString())
        }
    }

    /** Several pipelines can write to the same table, e.g. energy_projects */
    private fun saveSources(pipeline: TablePipeline<*>) {
        pipeline.sources.forEach(sources::save)
        for (table in pipeline.to) {
            val all = pipelines.filter { table in it.to }.flatMap { it.sources }.map { it.id }.toSet()
            pipeline.sources.forEach { sources.addToTable(table, it, all) }
        }
    }
}
