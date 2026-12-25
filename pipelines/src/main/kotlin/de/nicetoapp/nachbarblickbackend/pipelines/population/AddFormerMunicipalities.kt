package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineBuilder
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.time.LocalDate

data class PopulationHistory(val years: List<PopulationYear>, val changes: List<MunicipalityChange>)

/**
 * Counts the residents of municipalities that no longer exist to those they belong to today, so that these do not seem to grow in the year of the
 * merger. If one was divided, each gets as many as moved there. Those without a known change stay as they are.
 */
class AddFormerMunicipalities(private val store: PopulationStore) : PipelineBuilder<PopulationHistory, List<PopulationYear>> {
    override val name = "add_former_municipalities"

    override fun build(data: PopulationHistory, report: PipelineReport): List<PopulationYear> {
        val successors = Successors(store.municipalityKeys(), data.changes)
        val divided = mutableSetOf<MunicipalityKey>()
        val years = data.years.map { year ->
            val totals = mutableMapOf<MunicipalityKey, Int?>()
            for ((key, total) in year.totals) {
                val shares = successors.of(key, year.date)
                if (shares.size > 1) divided += key
                for ((today, part) in divide(total, shares)) {
                    // One unknown part makes the whole unknown, otherwise it would be too small
                    totals[today] = if (today in totals) totals[today]?.let { sum -> part?.plus(sum) } else part
                }
            }
            year.copy(totals = totals)
        }
        if (divided.isNotEmpty()) report.note("${divided.size} former municipalities divided between several")
        return years
    }

    override fun check(before: PopulationHistory, after: List<PopulationYear>, effect: StepEffect) {
        val today = store.municipalityKeys()
        val former = before.years.flatMap { it.totals.keys }.toSet() - today
        val left = after.flatMap { it.totals.keys }.toSet() - today
        effect.show("${former.size - left.size} of ${former.size} former municipalities added to those of today")
        if (former.isNotEmpty() && left.size == former.size) effect.warn("no effect")
        // Unknown numbers can make a total unknown, but nobody may be counted twice
        val more = before.years.zip(after).filter { (old, new) -> new.residents > old.residents }
        if (more.isNotEmpty()) effect.warn("more residents than before in ${more.joinToString { it.first.date.year.toString() }}")
    }

    /** Whole numbers with the same sum: what is left after rounding goes to the largest */
    private fun divide(total: Int?, shares: Map<MunicipalityKey, Double>): Map<MunicipalityKey, Int?> {
        if (total == null || shares.size == 1) return shares.mapValues { total }
        val parts = shares.mapValues { (total * it.value).toInt() }
        val largest = shares.maxBy { it.value }.key
        return parts + (largest to parts.getValue(largest) + total - parts.values.sum())
    }
}

/** Follows the [changes] to the municipalities of [today] */
private class Successors(private val today: Set<MunicipalityKey>, changes: List<MunicipalityChange>) {
    /** For each old municipality, how many went where on which day */
    private val changes = changes.groupBy { it.old }
        .mapValues { (_, all) -> all.groupBy { it.date }.toSortedMap().mapValues { (_, day) -> day.groupBy { it.new }.mapValues { (_, same) -> same.sumOf { it.residents } } } }

    /** Which share each of today's municipalities has. Only [key] itself if it still exists or nothing is known */
    fun of(key: MunicipalityKey, date: LocalDate): Map<MunicipalityKey, Double> = follow(key, date, MAX_CHANGES).ifEmpty { mapOf(key to 1.0) }

    private fun follow(key: MunicipalityKey, date: LocalDate, left: Int): Map<MunicipalityKey, Double> {
        if (key in today) return mapOf(key to 1.0)
        if (left == 0) return emptyMap()
        val real = changes[key].orEmpty().filterValues { it.keys != setOf(key) }
        // The numbers can still be of the old areas, although the change was some days before
        val day = real.keys.firstOrNull { it > date } ?: real.keys.lastOrNull() ?: return emptyMap()
        val parts = real.getValue(day)
        val sum = parts.values.sum()
        val shares = mutableMapOf<MunicipalityKey, Double>()
        for ((next, residents) in parts) {
            val share = if (sum > 0) residents.toDouble() / sum else 1.0 / parts.size
            if (share > 0) follow(next, maxOf(day, date), left - 1).forEach { (key, part) -> shares.merge(key, share * part, Double::plus) }
        }
        return shares
    }

    private companion object {
        /** Against changes in a circle */
        const val MAX_CHANGES = 12
    }
}
