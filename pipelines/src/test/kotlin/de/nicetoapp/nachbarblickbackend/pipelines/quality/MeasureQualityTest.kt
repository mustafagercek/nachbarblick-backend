package de.nicetoapp.nachbarblickbackend.pipelines.quality

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MeasureQualityTest {
    private val type = QualityKey("schools", "", "school_types")
    private val name = QualityKey("schools", "", "name")

    @Test
    fun `compares with the last time and saves only changes`() {
        val saved = mutableListOf(QualityValue(type, 10, 5), QualityValue(name, 10, 10))
        val history = object : QualityHistory {
            override fun latest() = saved.associateBy { it.key }
            override fun add(values: List<QualityValue>) { saved += values }
        }
        val now = listOf(QualityValue(type, 10, 6), QualityValue(name, 10, 10))
        val quality = MeasureQuality(object : QualityMeter { override fun measure() = now }, history)

        assertEquals(listOf(5 to true, 10 to false), quality.run(save = false).map { it.before?.filled to it.isChange })
        assertEquals(2, saved.size)
        quality.run(save = true)
        assertEquals(now.first(), saved.last())
        assertEquals(listOf(false, false), quality.run(save = true).map { it.isChange })
        assertEquals(3, saved.size)
    }

    @Test
    fun `finds what changed during a run, also if all rows are gone`() {
        val history = object : QualityHistory {
            override fun latest() = error("not needed")
            override fun add(values: List<QualityValue>) = error("not needed")
        }
        val quality = MeasureQuality(object : QualityMeter { override fun measure() = listOf(QualityValue(type, 10, 6)) }, history)
        assertEquals(emptyList<QualityChange>(), quality.changesSince(listOf(QualityValue(type, 10, 6))))
        val changes = quality.changesSince(listOf(QualityValue(type, 10, 5), QualityValue(name, 10, 10)))
        assertEquals(listOf(6 to false, 0 to true), changes.map { it.now.filled to it.isWorse })
    }

    @Test
    fun `worse is only a clearly lower share`() {
        fun isWorse(before: QualityValue?, now: QualityValue) = QualityChange(now, before).isWorse
        assertEquals(
            listOf(true, false, false, true, false),
            listOf(
                isWorse(QualityValue(type, 100, 50), QualityValue(type, 100, 49)), isWorse(QualityValue(type, 1000, 500), QualityValue(type, 1000, 499)),
                isWorse(QualityValue(type, 100, 50), QualityValue(type, 80, 45)), isWorse(QualityValue(type, 100, 50), QualityValue(type, 0, 0)),
                isWorse(null, QualityValue(type, 100, 0)),
            ),
        )
    }

    @Test
    fun `no rows are not 0 percent`() {
        assertEquals(null, QualityValue(type, 0, 0).percent)
        assertEquals(25.0, QualityValue(type, 8, 2).percent)
        assertThrows<IllegalArgumentException> { QualityValue(type, 1, 2) }
    }
}
