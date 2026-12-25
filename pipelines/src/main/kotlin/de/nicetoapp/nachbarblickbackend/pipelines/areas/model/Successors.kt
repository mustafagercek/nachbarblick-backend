package de.nicetoapp.nachbarblickbackend.pipelines.areas.model

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.MunicipalityChange
import java.time.LocalDate

/** Follows the [changes] to the municipalities of [today] */
class Successors(private val today: Set<MunicipalityKey>, changes: List<MunicipalityChange>) {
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
