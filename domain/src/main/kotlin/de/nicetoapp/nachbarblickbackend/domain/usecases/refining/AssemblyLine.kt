package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.ports.CleaningRule
import de.nicetoapp.nachbarblickbackend.domain.ports.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.ResolutionRule
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.WhatTheSourceSays

/**
 * The way of one kind of place from the raw rows to the finished ones:
 *
 * ```
 * raw rows -> intake -> clean -> enrich -> resolve -> corrections -> finished rows
 * ```
 *
 * Every station is optional, but the order is fixed. [resolve] needs the values from [enrich]: two schools of different types
 * are not the same. It also passes them on to the row that stays.
 */
class AssemblyLine private constructor(val kind: AmenityKind, private val stations: List<Station>) {
    constructor(kind: AmenityKind) : this(kind, emptyList())

    /** The sources that deliver this kind. Rows of any other source are an error, so that none comes in unnoticed */
    fun intake(vararg sources: Source) = then(Station(Stage.INTAKE, emptyList(), sources.map { it.id }))

    /** Takes out rows that are no place of their kind */
    fun clean(vararg rules: CleaningRule) = then(Station(Stage.CLEANING, rules.map(::Clean), rules.map { it.name }))

    /**
     * Finds missing values, one station for each column. [methods]: the strongest first, the first one with an answer wins.
     * Those before [WhatTheSourceSays] know better than the source and are asked about all places, those after it only about gaps.
     */
    fun enrich(column: RefinedField, vararg methods: EnrichmentMethod): AssemblyLine {
        require(column in kind.columns) { "$kind has no column $column" }
        require(stations.none { it.column == column }) { "$column of $kind has two stations" }
        require(methods.count { it == WhatTheSourceSays } == 1) { "$column: say where the source comes in the order" }
        // Of several findings the last one counts, so of the methods that overwrite the source the strongest comes last
        val overwrite = methods.takeWhile { it != WhatTheSourceSays }.reversed().map { Enrich(column, it, onlyGaps = false) }
        val fillGaps = methods.dropWhile { it != WhatTheSourceSays }.drop(1).map { Enrich(column, it, onlyGaps = true) }
        return then(Station(Stage.ENRICHMENT, overwrite + fillGaps, methods.map { it.name }, column))
    }

    /** Puts rows together that are the same place */
    fun resolve(vararg rules: ResolutionRule) = then(Station(Stage.RESOLUTION, rules.map(::Resolve), rules.map { it.name }))

    private fun then(next: Station): AssemblyLine {
        val last = stations.lastOrNull()?.stage
        require(last == null || last <= next.stage) { "${next.stage} of $kind must come before $last" }
        return AssemblyLine(kind, stations + next)
    }

    /** [column]: only intake, cleaning and what fills this column */
    internal fun stations(column: RefinedField? = null): List<Station> {
        if (column == null) return stations
        require(stations.any { it.column == column }) {
            "Nothing refines ${column.name.lowercase()} of ${kind.name.lowercase()}. There is: ${stations.mapNotNull { it.column?.name?.lowercase() }.joinToString().ifEmpty { "nothing" }}"
        }
        return stations.filter { it.stage <= Stage.CLEANING || it.column == column }
    }
}

/** [names]: of the steps as they were configured, for the intake the sources. [column]: only for enrichment */
internal class Station(val stage: Stage, val steps: List<RefinementStep>, private val names: List<String>, val column: RefinedField? = null) {
    val overview get() = StationOverview(stage, column, names)
}
