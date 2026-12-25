package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.FakeRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDate

class PopulationPipelineTest {
    private class FakePopulationStore(val keys: Set<MunicipalityKey>) : PopulationStore {
        var saved: List<PopulationCount>? = null
        override fun municipalityKeys() = keys
        override fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean) = ImportResult(counts.size, 0, 0).also { saved = counts }
    }

    private fun importPopulation(totals: Map<MunicipalityKey, Int?>, store: PopulationStore) =
        populationTable(FakeRaw(), store, { listOf(PopulationYear(LocalDate.of(2025, 12, 31), totals)) })

    @Test
    fun `population leaves out unknown totals and former municipalities`() {
        val (a, b, former) = listOf("08136001", "08136002", "08136999").map(::MunicipalityKey)
        val store = FakePopulationStore(setOf(a, b))
        val result = importPopulation(mapOf(a to 0, b to null, former to 5), store).run()
        assertEquals(listOf(PopulationCount(a, LocalDate.of(2025, 12, 31), 0)), store.saved)
        assertEquals(listOf("1 former municipalities left out"), result.notes)
    }

    @Test
    fun `population stops when a year is too small`() {
        val keys = List(100) { MunicipalityKey("08136%03d".format(it)) }
        val store = FakePopulationStore(keys.toSet())
        assertThrows<SuspiciousImport> { importPopulation(keys.take(97).associateWith { 1 }, store).run() }
        assertNull(store.saved)
        importPopulation(keys.take(98).associateWith { 1 }, store).run()
        assertEquals(98, store.saved?.size)
    }

    private val keys = List(3) { MunicipalityKey("0813600$it") }

    /** One list of totals for each year from 2024 on */
    private fun years(vararg totals: List<Int?>) = totals.mapIndexed { i, all -> PopulationYear(LocalDate.of(2024 + i, 12, 31), keys.zip(all).toMap()) }

    @Test
    fun `warns if many residents are left out`() {
        val step = LeaveOutFormerMunicipalities(FakePopulationStore(keys.take(2).toSet()))
        fun check(years: List<PopulationYear>) = StepEffect().also { step.check(years, step.refine(years, PipelineReport()), it) }
        val effect = check(years(listOf(500, 480, 20), listOf(500, 495, 5)))
        assertEquals(listOf("residents left out: 2024 2.00 %, 2025 0.50 %"), effect.numbers)
        assertEquals(listOf("more than 1.0 % of the residents are missing in 1 years: 2024 2.00 %"), effect.warnings)
        assertEquals(emptyList<String>(), check(years(listOf(500, 500, null))).warnings)
    }

    @Test
    fun `shows jumps and warns if the latest year does not fit`() {
        fun check(years: List<PopulationYear>) = StepEffect().also { CountPerYear.check(years, CountPerYear.build(years, PipelineReport()), it) }
        // The first one jumps over the unknown year, the second one is too small to count
        val effect = check(years(listOf(1000, 100, 98_900), listOf(null, 250, 98_900), listOf(1300, 250, 98_900)))
        assertEquals(
            listOf("8 numbers, unknown: 2025 1", "1 jumps by more than 20 % from one number to the next", "  08136000: 1000 -> 1300 in 2026", "all residents 2025 -> 2026: +1.31 %"), effect.numbers,
        )
        assertEquals(emptyList<String>(), effect.warnings)
        assertEquals(listOf("all residents 2024 -> 2025: -3.00 %"), check(years(listOf(100, 100, 100), listOf(100, 100, 91))).warnings)
        assertEquals(1, check(years(listOf(1, 1, 1))).numbers.count { "numbers" in it })
    }
}
