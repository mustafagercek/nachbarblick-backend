package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineBuilder
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport

/** One row for each municipality and year. Unknown totals get none, because that is not 0 */
object CountPerYear : PipelineBuilder<List<PopulationYear>, List<PopulationCount>> {
    override val name = "count_per_year"

    override fun build(data: List<PopulationYear>, report: PipelineReport) = data.flatMap { year ->
        year.totals.mapNotNull { (key, total) -> total?.let { PopulationCount(key, year.date, it) } }
    }
}
