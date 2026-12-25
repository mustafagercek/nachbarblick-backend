package de.nicetoapp.nachbarblickbackend.pipelines.population.steps

import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineBuilder
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.util.Locale
import kotlin.math.abs

/** One row for each municipality and year. Unknown totals get none, because that is not 0 */
object CountPerYear : PipelineBuilder<List<PopulationYear>, List<PopulationCount>> {
    override val name = "count_per_year"

    override fun build(data: List<PopulationYear>, report: PipelineReport) = data.flatMap { year ->
        year.totals.mapNotNull { (key, total) -> total?.let { PopulationCount(key, year.date, it) } }
    }

    override fun check(before: List<PopulationYear>, after: List<PopulationCount>, effect: StepEffect) {
        val unknown = before.associate { year -> year.date.year to year.totals.values.count { it == null } }.filterValues { it > 0 }
        effect.show("${after.size} numbers, unknown: ${unknown.entries.joinToString { (year, count) -> "$year $count" }.ifEmpty { "none" }}")

        // Hardly any place grows or shrinks like this in one year, mostly it was merged with another one
        val jumps = after.groupBy { it.municipality }.values.flatMap { counts -> counts.sortedBy { it.date }.zipWithNext() }
            .filter { (old, new) -> abs(new.total - old.total) > maxOf(MIN_JUMP, old.total * JUMP_SHARE) }
        effect.show("${jumps.size} jumps by more than ${(100 * JUMP_SHARE).toInt()} % from one number to the next")
        jumps.sortedByDescending { (old, new) -> abs(new.total - old.total) }.take(3).forEach { (old, new) ->
            effect.show("  ${new.municipality.value}: ${old.total} -> ${new.total} in ${new.date.year}")
        }

        // Only the latest year, the others have been looked at. So far the largest change was 1.6 %, from 2011 to 2012
        val (old, new) = before.sortedBy { it.date }.takeLast(2).takeIf { it.size == 2 } ?: return
        val change = 100.0 * new.residents / old.residents - 100
        val text = "all residents ${old.date.year} -> ${new.date.year}: ${String.format(Locale.ROOT, "%+.2f", change)} %"
        effect.show(text)
        if (abs(change) > MAX_CHANGE_PERCENT) effect.warn(text)
    }

    private const val MIN_JUMP = 200.0
    private const val JUMP_SHARE = 0.2
    private const val MAX_CHANGE_PERCENT = 2.0
}
