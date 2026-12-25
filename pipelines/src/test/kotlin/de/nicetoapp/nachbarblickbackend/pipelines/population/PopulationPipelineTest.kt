package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.DestatisChanges
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.MunicipalityChange
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.changeRecords
import de.nicetoapp.nachbarblickbackend.pipelines.population.database.PopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.AddFormerMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.CountPerYear
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.LeaveOutFormerMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.population.steps.PopulationHistory
import de.nicetoapp.nachbarblickbackend.pipelines.shared.FakeRaw
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Xlsx
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PopulationPipelineTest {
    private class FakePopulationStore(val keys: Set<MunicipalityKey>) : PopulationStore {
        var saved: List<PopulationCount>? = null
        override fun municipalityKeys() = keys
        override fun save(counts: List<PopulationCount>, fresh: Boolean) = ImportResult(counts.size, 0, 0).also { saved = counts }
    }

    private fun importPopulation(totals: Map<MunicipalityKey, Int?>, store: PopulationStore) =
        populationTable(FakeRaw(), store, { listOf(PopulationYear(LocalDate.of(2025, 12, 31), totals)) }, { emptyList() })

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

    private fun change(year: Int, old: String, new: String, residents: Int = 0) = MunicipalityChange(LocalDate.of(year, 1, 1), MunicipalityKey(old), MunicipalityKey(new), residents)

    private fun addFormer(year: Int, totals: Map<String, Int?>, vararg changes: MunicipalityChange): Pair<Map<String, Int?>, StepEffect> {
        val step = AddFormerMunicipalities(FakePopulationStore(setOf("08136001", "08136002").map(::MunicipalityKey).toSet()))
        val data = PopulationHistory(listOf(PopulationYear(LocalDate.of(year, 12, 31), totals.mapKeys { MunicipalityKey(it.key) })), changes.toList())
        val after = step.build(data, PipelineReport())
        return after.single().totals.mapKeys { it.key.value } to StepEffect().also { step.check(data, after, it) }
    }

    @Test
    fun `former municipalities count to those they belong to today`() {
        // Got a new key in 2012, merged in 2015
        val (totals, effect) = addFormer(2010, mapOf("08136001" to 100, "08136900" to 50), change(2012, "08136900", "08136901"), change(2015, "08136901", "08136001", 40))
        assertEquals(mapOf("08136001" to 150), totals)
        assertEquals(listOf("1 of 1 former municipalities added to those of today"), effect.numbers)
        assertEquals(emptyList<String>(), effect.warnings)
        // Divided: nobody gets lost by rounding
        assertEquals(mapOf("08136001" to 134, "08136002" to 67), addFormer(2010, mapOf("08136900" to 201), change(2012, "08136900", "08136001", 20), change(2012, "08136900", "08136002", 10)).first)
        // First gives away an area without residents, then it is dissolved
        val twice = arrayOf(change(2012, "08136900", "08136900", 50), change(2012, "08136900", "08136002", 0), change(2013, "08136900", "08136001", 50))
        assertEquals(mapOf("08136001" to 50), addFormer(2010, mapOf("08136900" to 50), *twice).first)
        // One that still exists keeps all, also if it gave something away
        assertEquals(mapOf("08136001" to 100), addFormer(2010, mapOf("08136001" to 100), change(2012, "08136001", "08136002", 10)).first)
        // The number is still of the old area
        assertEquals(mapOf("08136001" to 50), addFormer(2015, mapOf("08136900" to 50), change(2015, "08136900", "08136001", 50)).first)
    }

    @Test
    fun `an unknown former municipality makes the total unknown`() {
        val merged = change(2015, "08136900", "08136001", 40)
        assertEquals(mapOf("08136001" to null), addFormer(2010, mapOf("08136001" to 100, "08136900" to null), merged).first)
        assertEquals(mapOf("08136001" to null), addFormer(2010, mapOf("08136900" to 5, "08136001" to null), merged).first)
        val (totals, effect) = addFormer(2010, mapOf("08136900" to 5), change(2015, "08136900", "08136901"), change(2016, "08136901", "08136900"))
        assertEquals(mapOf("08136900" to 5), totals)
        assertEquals(listOf("no effect"), effect.warnings)
    }

    @Test
    fun `reads the changes from an Excel file`(@TempDir folder: Path) {
        val file = folder.resolve("2018.xlsx")
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            fun add(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            val texts = listOf("06/2018/0002-R", "06437002", "06437016", "01.01.2018", "AGS")
            add("xl/sharedStrings.xml", "<sst xmlns=\"m\">${texts.joinToString("") { "<si><r><t>${it.take(2)}</t></r><r><t>${it.drop(2)}</t></r></si>" }}</sst>")
            fun row(number: Int, vararg cells: Pair<String, Any>) = "<row>" + cells.joinToString("") { (column, value) ->
                if (value is Int) "<c r=\"$column$number\" t=\"s\"><v>$value</v></c>" else "<c r=\"$column$number\"><v>$value</v></c>"
            } + "<c r=\"Z$number\"/></row>"
            val change = arrayOf<Pair<String, Any>>("A" to 0, "D" to 1, "J" to 2, "H" to "6399", "M" to 3)
            add("xl/worksheets/sheet2.xml", "<worksheet xmlns=\"m\"><sheetData>${row(5, "D" to 4)}${row(8, *change)}${row(9, *change)}${row(10, "A" to 0, "D" to 1, "J" to 2, "M" to "40179")}</sheetData></worksheet>")
        }
        val records = changeRecords(2018, Xlsx(file).rows(sheet = 2))
        val id = "2018:06/2018/0002-R:06437002:06437016"
        assertEquals(listOf(id, "$id:2", "$id:3"), records.map { it.externalId })
        val (old, new) = listOf("06437002", "06437016").map(::MunicipalityKey)
        val first = MunicipalityChange(LocalDate.of(2018, 1, 1), old, new, 6399)
        assertEquals(listOf(first, first, MunicipalityChange(LocalDate.of(2010, 1, 1), old, new, 0)), DestatisChanges.interpret(records))
    }
}
