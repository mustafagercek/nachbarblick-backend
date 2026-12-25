package de.nicetoapp.nachbarblickbackend.pipelines.population.steps

import de.nicetoapp.nachbarblickbackend.pipelines.population.database.PopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.util.Locale

/**
 * Keeps only municipalities that still exist, there is no boundary for the others. Those that were merged into another one have been
 * added to it by [AddFormerMunicipalities], so that only a few without residents should be left.
 */
class LeaveOutFormerMunicipalities(private val store: PopulationStore) : PipelineStep<List<PopulationYear>> {
    override val name = "leave_out_former_municipalities"

    override fun refine(data: List<PopulationYear>, report: PipelineReport): List<PopulationYear> {
        val today = store.municipalityKeys()
        val former = data.flatMap { it.totals.keys }.toSet() - today
        report.note("${former.size} former municipalities left out")
        return data.map { it.copy(totals = it.totals.filterKeys(today::contains)) }
    }

    override fun check(before: List<PopulationYear>, after: List<PopulationYear>, effect: StepEffect) {
        val lost = before.zip(after) { all, kept -> all.date.year to if (all.residents == 0L) 0.0 else 100 - 100.0 * kept.residents / all.residents }
        fun text(years: List<Pair<Int, Double>>) = years.joinToString { (year, percent) -> "$year ${String.format(Locale.ROOT, "%.2f", percent)} %" }
        effect.show("residents left out: ${text(lost)}")
        val tooMany = lost.filter { it.second > MAX_LOST_PERCENT }
        if (tooMany.isNotEmpty()) effect.warn("more than $MAX_LOST_PERCENT % of the residents are missing in ${tooMany.size} years: ${text(tooMany)}")
    }

    private companion object {
        const val MAX_LOST_PERCENT = 1.0
    }
}
