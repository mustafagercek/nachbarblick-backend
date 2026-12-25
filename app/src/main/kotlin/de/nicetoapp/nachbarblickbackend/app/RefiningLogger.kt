package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.LineOverview
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefiningListener
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import java.time.Instant

/**
 * Shows how the assembly lines are configured, which one is running, and what each station did as soon as it is done:
 *
 * ```
 * [1/29] school
 *     1 intake                    5310 rows         osm 5310
 *     2 cleaning                  5310 -> 4637      no_real_school -673
 *     ...
 * [2/29] childcare                7679 -> 7266      resolution: merge_nested -370, merge_nearby -43
 * ```
 *
 * [examples]: also each step, with some of its mistakes
 */
internal class RefiningLogger(private val examples: Boolean, private val print: (String) -> Unit) : RefiningListener {
    private var start = Instant.now()
    private var position = ""
    private var isShort = false

    override fun configured(lines: List<LineOverview>) = configuration(lines).forEach(print)

    override fun lineStarted(line: LineOverview, number: Int, total: Int, rows: Map<String, Int>) {
        start = Instant.now()
        position = "[${"$number".padStart("$total".length)}/$total] ${line.kind.text}"
        // Intake and corrections are in every line, they do not make it a long one
        isShort = !examples && line.stations.filter { it.stage != Stage.CORRECTION && it.stage != Stage.INTAKE }.size <= 1
        if (!isShort) {
            print(position)
            print(intakeReport(rows))
        }
    }

    override fun stepStarted(kind: AmenityKind, stage: Stage, step: String) {
        if (examples) print("    ${stage.text}: trying $step ...")
    }

    override fun stepFinished(check: StepCheck) {
        if (examples && check.findings.isNotEmpty()) details(check).forEach { print("      $it") }
    }

    override fun stageFinished(stage: Stage, steps: List<StepCheck>) {
        if (!isShort) stationReport(stage, steps).forEach(print)
    }

    override fun lineFinished(result: TableResult) {
        if (isShort) print("${position.padEnd(SHORT)}${shortReport(result)}") else (resultReport(result) + "    done in ${since(start)}").forEach(print)
    }

    private companion object {
        /** So that the numbers are below those of the stations */
        const val SHORT = 28
    }
}
