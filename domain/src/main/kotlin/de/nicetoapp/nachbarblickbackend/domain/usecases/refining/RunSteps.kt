package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.HIDDEN
import de.nicetoapp.nachbarblickbackend.domain.model.details
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementRun
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.WithoutAnswers
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.change
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.compare
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.count

/** Runs [steps] one after the other, each on the result of those before it, and measures the places after each one */
internal fun refineAndCheck(
    steps: List<RefinementStep>, kind: AmenityKind, run: RefinementRun, started: (String) -> Unit = {}, done: (StepCheck) -> Unit = {},
): TableResult {
    val places = run.places(kind)
    // Nothing is refined yet, so this is what the source says
    var current = places.all()
    val source = current.associateBy { it.id }
    val before = count(kind, current)
    return TableResult(kind, before, steps.mapIndexed { order, step ->
        started(step.name)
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
        StepCheck(
            kind, step.stage, step.name, (step as? Enrich)?.column, step.guesses, findings.groupingBy { it.field }.eachCount(),
            count(kind, old), count(kind, current), new, lost, agreement, suspicious,
        ).also(done)
    })
}
