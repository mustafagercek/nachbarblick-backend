package de.nicetoapp.nachbarblickbackend.pipelines.places.measurement

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns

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
    val kind: AmenityKind, val stage: Stage, val step: String, val column: RefinedField?, val guesses: Boolean, val findings: Map<RefinedField, Int>,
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
