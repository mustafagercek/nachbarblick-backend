package de.nicetoapp.nachbarblickbackend.pipelines.places.assembly

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage

/** How an [AssemblyLine] is configured */
data class LineOverview(val kind: AmenityKind, val stations: List<StationOverview>)

/** [column]: only for enrichment, then [steps] are its methods, for the intake the sources, the strongest first and with the source at its place */
data class StationOverview(val stage: Stage, val column: RefinedField?, val steps: List<String>)

/** Follows a run: first [configured], then for each line [lineStarted], its steps and stations, and [lineFinished] */
interface RefiningListener {
    /** All lines of this run, before anything happens */
    fun configured(lines: List<LineOverview>) {}

    /** [number]: starts with 1. [rows]: how many each source delivers */
    fun lineStarted(line: LineOverview, number: Int, total: Int, rows: Map<String, Int>) {}
    fun stepStarted(kind: AmenityKind, stage: Stage, step: String) {}
    fun stepFinished(check: StepCheck) {}

    /** After all steps of a [stage]. Enrichment is one stage, even with several columns */
    fun stageFinished(stage: Stage, steps: List<StepCheck>) {}
    fun lineFinished(result: TableResult) {}

    companion object {
        val NONE = object : RefiningListener {}
    }
}
