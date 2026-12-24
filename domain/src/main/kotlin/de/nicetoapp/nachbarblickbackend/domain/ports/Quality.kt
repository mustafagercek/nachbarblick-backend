package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue

interface QualityMeter {
    fun measure(): List<QualityValue>
}

/** Must survive a reset of the database */
interface QualityHistory {
    fun latest(): Map<QualityKey, QualityValue>
    fun add(values: List<QualityValue>)
}
