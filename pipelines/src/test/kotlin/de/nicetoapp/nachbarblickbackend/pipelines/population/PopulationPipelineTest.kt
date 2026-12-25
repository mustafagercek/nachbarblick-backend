package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.FakeRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult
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
}
