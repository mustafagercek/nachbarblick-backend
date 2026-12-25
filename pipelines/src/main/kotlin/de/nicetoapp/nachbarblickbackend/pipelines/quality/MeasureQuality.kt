package de.nicetoapp.nachbarblickbackend.pipelines.quality

/** Shows how complete the data is and what changed since the last time, for example through a new refining step */
class MeasureQuality(private val meter: QualityMeter, private val history: QualityHistory) {
    /** [save]: only what changed is added to the history */
    fun run(save: Boolean): List<QualityChange> {
        val before = history.latest()
        val changes = meter.measure().map { QualityChange(it, before[it.key]) }
        if (save) changes.filter { it.isChange }.map { it.now }.takeIf { it.isNotEmpty() }?.let(history::add)
        return changes
    }

    fun measure(): List<QualityValue> = meter.measure()

    /** What is different now from [before], without the history */
    fun changesSince(before: List<QualityValue>): List<QualityChange> {
        val old = before.associateBy { it.key }
        val now = meter.measure()
        val gone = (old.keys - now.map { it.key }.toSet()).map { QualityValue(it, 0, 0) }
        return (now + gone).map { QualityChange(it, old[it.key]) }.filter { it.isChange }
    }
}
