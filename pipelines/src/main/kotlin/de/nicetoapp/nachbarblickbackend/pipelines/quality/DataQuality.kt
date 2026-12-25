package de.nicetoapp.nachbarblickbackend.pipelines.quality

/** [group]: e.g. the kind of place, empty if the table has none. [field]: [COMPLETE] = all important fields together */
data class QualityKey(val table: String, val group: String, val field: String) {
    companion object {
        const val COMPLETE = "complete"
    }
}

/**
 * How many rows have a field filled. That does not mean that the value is correct.
 * [total]: only rows that need the field. A playground needs no name. [total] matters too: hiding rows also raises the share
 */
data class QualityValue(val key: QualityKey, val total: Int, val filled: Int) {
    init {
        require(filled in 0..total) { "$key: $filled of $total" }
    }

    /** Null if there are no rows */
    val percent: Double? get() = if (total == 0) null else filled * 100.0 / total
}

/** [before]: null if it was never measured */
data class QualityChange(val now: QualityValue, val before: QualityValue?) {
    val isChange get() = now != before

    /** The share fell by at least half a percentage point, or all rows are gone. Less is normal, new places are often incomplete */
    val isWorse: Boolean get() {
        val old = before?.percent ?: return false
        return old - (now.percent ?: return true) >= 0.5
    }
}
