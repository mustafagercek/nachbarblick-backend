package de.nicetoapp.nachbarblickbackend.pipelines.quality

interface QualityMeter {
    fun measure(): List<QualityValue>
}

/** Must survive a reset of the database */
interface QualityHistory {
    fun latest(): Map<QualityKey, QualityValue>
    fun add(values: List<QualityValue>)
}
