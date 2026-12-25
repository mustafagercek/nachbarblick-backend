package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.HIDDEN
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.model.details
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementRun
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.WithoutAnswers
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.change
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.compare
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.count

/** Runs all assembly lines of [scope], one after the other. [only]: see [RefinementPlan.stations] */
internal fun runLines(plan: RefinementPlan, scope: RefineScope, only: RefinedField?, listener: RefiningListener, start: ((RefinementRun) -> List<TableResult>) -> List<TableResult>): List<TableResult> {
    val lines = plan.kinds(scope).associateWith { plan.stations(it, only) }
    val overviews = lines.map { (kind, stations) -> LineOverview(kind, stations.map { it.overview }) }
    listener.configured(overviews)
    return start { run -> overviews.mapIndexed { i, line -> runLine(line, i + 1, overviews.size, lines.getValue(line.kind).flatMap { it.steps }, run, listener) } }
}

/** Runs [steps] one after the other, each on the result of those before it, and measures the places after each one */
private fun runLine(line: LineOverview, number: Int, total: Int, steps: List<RefinementStep>, run: RefinementRun, listener: RefiningListener): TableResult {
    val kind = line.kind
    val places = run.places(kind)
    // Nothing is refined yet, so this is what the source says
    var current = places.all()
    val source = current.associateBy { it.id }
    val before = count(kind, current)
    val rows = run.rows(kind)
    line.stations.firstOrNull { it.stage == Stage.INTAKE }?.let { intake ->
        val unknown = rows.keys - intake.steps.toSet()
        require(unknown.isEmpty()) { "$kind also comes from $unknown, but its assembly line has only ${intake.steps}" }
    }
    listener.lineStarted(line, number, total, rows)
    val checks = mutableListOf<StepCheck>()
    steps.forEachIndexed { order, step ->
        listener.stepStarted(kind, step.stage, step.name)
        val agreement = if (step.guesses && kind.details.isNotEmpty()) compare(step.refine(WithoutAnswers(places, source)), source, kind.details) else emptyMap()
        val findings = step.refine(places)
        val old = current
        if (findings.isNotEmpty()) {
            run.save(step.stage, step.name, order, findings)
            current = places.all()
        }
        val suspicious = findings.filter { it.field == HIDDEN && it.value == "true" }.mapNotNull { finding ->
            val place = source[finding.amenityId] ?: return@mapNotNull null
            kind.details.firstOrNull()?.let { place[it] }?.let { "${place.name ?: "without a name"} $it: ${finding.reason}" }
        }
        val (new, lost) = change(kind, old, current, findings)
        checks += StepCheck(
            kind, step.stage, step.name, (step as? Enrich)?.column, step.guesses, findings.groupingBy { it.field }.eachCount(),
            count(kind, old), count(kind, current), new, lost, agreement, suspicious,
        ).also(listener::stepFinished)
        if (steps.getOrNull(order + 1)?.stage != step.stage) listener.stageFinished(step.stage, checks.filter { it.stage == step.stage })
    }
    return TableResult(kind, before, checks).also(listener::lineFinished)
}
