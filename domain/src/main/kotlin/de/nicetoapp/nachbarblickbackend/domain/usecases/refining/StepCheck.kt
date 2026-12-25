package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.DUPLICATE_OF
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.HIDDEN
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.model.details
import de.nicetoapp.nachbarblickbackend.domain.model.itemsOf
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementRun
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/** How many visible places there are, and how many of them have a value in each column */
data class PlaceCount(val total: Int, val filled: Map<RefinedField, Int>) {
    fun percent(field: RefinedField): Double? = filled[field]?.takeIf { total > 0 }?.let { it * 100.0 / total }
}

/** What a step says about places where the source knows the answer. [partly]: some words of a list are right, others missing or too many */
data class Agreement(val agree: Int, val partly: List<String>, val contradict: List<String>) {
    val total get() = agree + partly.size + contradict.size
    val percent get() = agree * 100.0 / total
}

/** What refining did to one kind of place */
data class TableResult(val kind: AmenityKind, val before: PlaceCount, val steps: List<StepCheck>) {
    val after get() = steps.lastOrNull()?.after ?: before
    val isChanged get() = steps.any { it.findings.isNotEmpty() }
}

/**
 * What one step did to the places of one kind. [column]: only if the step fills a single one.
 * [new]: values nobody knew before. [lost]: places that had a value and now have none, also not where they were merged into.
 * [suspicious]: places the step hides although the source knows the most important detail, e.g. the type of a school
 */
data class StepCheck(
    val kind: AmenityKind, val step: String, val column: RefinedField?, val guesses: Boolean, val findings: Map<RefinedField, Int>,
    val before: PlaceCount, val after: PlaceCount, val new: Map<RefinedField, Int>, val lost: Map<RefinedField, List<String>>,
    val agreement: Map<RefinedField, Agreement>, val suspicious: List<String>,
) {
    /** In percentage points, 0 if there is nothing to compare */
    fun points(field: RefinedField): Double = (after.percent(field) ?: return 0.0) - (before.percent(field) ?: return 0.0)

    /** What made the data worse, or is wrong too often. Empty = fine */
    val warnings: List<String> = buildList {
        for (field in kind.columns) {
            val lost = lost[field].orEmpty()
            if (lost.isNotEmpty()) add("worse: ${lost.size} ${kind.text} lost their ${field.text}, e.g. ${lost.take(3).joinToString()}")
            else if (points(field) <= -MAX_DROP && after.total >= ENOUGH) {
                add("worse: ${field.text} of ${kind.text} fell by ${"%.1f".format(java.util.Locale.ROOT, -points(field))} points")
            }
        }
        for ((field, result) in agreement) if (result.total >= ENOUGH && result.percent < MIN_AGREEMENT) {
            add("fine-tune: ${field.text} is right in only ${result.agree} of ${result.total} cases the source knows, should be $MIN_AGREEMENT %")
        }
    }

    companion object {
        /** Merging and hiding shift the shares a little */
        const val MAX_DROP = 0.5
        const val MIN_AGREEMENT = 95
        /** With fewer cases a percentage says nothing */
        const val ENOUGH = 20
    }
}

/** Steps that found nothing for any kind and could go. Only says something after a run for all places */
fun uselessSteps(tables: List<TableResult>): List<String> =
    tables.flatMap { it.steps }.filter { it.guesses }.groupBy { it.step }.filterValues { steps -> steps.all { it.findings.isEmpty() } }.keys.toList()

private val Enum<*>.text get() = name.lowercase()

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
            run.save(step, order, findings)
            current = places.all()
        }
        val suspicious = findings.filter { it.field == HIDDEN && it.value == "true" }.mapNotNull { finding ->
            val place = source[finding.amenityId] ?: return@mapNotNull null
            kind.details.firstOrNull()?.let { place[it] }?.let { "${place.name ?: "without a name"} $it: ${finding.reason}" }
        }
        val (new, lost) = change(kind, old, current, findings)
        StepCheck(
            kind, step.name, (step as? FillColumn)?.field, step.guesses, findings.groupingBy { it.field }.eachCount(),
            count(kind, old), count(kind, current), new, lost, agreement, suspicious,
        ).also(done)
    })
}

private fun count(kind: AmenityKind, places: List<RefinableAmenity>) = PlaceCount(places.size, kind.columns.associateWith { field -> places.count { it[field] != null } })

private fun change(
    kind: AmenityKind, before: List<RefinableAmenity>, after: List<RefinableAmenity>, findings: List<Refinement>,
): Pair<Map<RefinedField, Int>, Map<RefinedField, List<String>>> {
    val now = after.associateBy { it.id }
    val mergedInto = findings.filter { it.field == DUPLICATE_OF && it.value != null }.associate { it.amenityId to it.value!!.toInt() }
    // Where each place went. Hidden ones went nowhere, that is no loss
    val destination = before.mapNotNull { old -> (now[old.id] ?: now[mergedInto[old.id]])?.let { old to it } }
    val new = mutableMapOf<RefinedField, Int>()
    val lost = mutableMapOf<RefinedField, List<String>>()
    for (field in kind.columns) {
        val known = destination.filter { (old, _) -> old[field] != null }
        known.filter { (_, place) -> place[field] == null }.map { (old, _) -> old.name ?: "number ${old.id}" }.takeIf { it.isNotEmpty() }?.let { lost[field] = it }
        val knownBefore = known.map { (_, place) -> place.id }.toSet()
        after.count { it[field] != null && it.id !in knownBefore }.takeIf { it > 0 }?.let { new[field] = it }
    }
    return new to lost
}

private fun compare(findings: List<Refinement>, source: Map<Int, RefinableAmenity>, fields: List<RefinedField>): Map<RefinedField, Agreement> =
    fields.associateWith { field ->
        var agree = 0
        val partly = mutableListOf<String>()
        val contradict = mutableListOf<String>()
        for (finding in findings.filter { it.field == field }) {
            val place = source[finding.amenityId] ?: continue
            val known = place[field] ?: continue
            val example = "${place.name}: step ${finding.value}, source $known"
            when {
                finding.value == known -> agree++
                (itemsOf(finding.value) intersect itemsOf(known)).isNotEmpty() -> partly += example
                else -> contradict += example
            }
        }
        Agreement(agree, partly, contradict)
    }.filterValues { it.total > 0 }

/** Hides the details the source states. The rest is as the earlier steps left it */
private class WithoutAnswers(private val places: RefinablePlaces, private val source: Map<Int, RefinableAmenity>) : RefinablePlaces by places {
    override fun all() = places.all().map { place ->
        val known = source[place.id] ?: return@map place
        kind.details.filter { known[it] != null }.fold(place) { result, field -> result.with(field, null) }
    }
}
