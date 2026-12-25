package de.nicetoapp.nachbarblickbackend.adapters.refining

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import org.apache.commons.csv.CSVFormat
import java.nio.file.Files
import java.nio.file.Path

/** Corrections by hand. A file and not a table, so that they survive a reset of the database */
class CorrectionsFromFile(private val file: Path) : RefinementStep {
    override val name = "corrections"
    override val guesses = false

    override fun refine(places: RefinablePlaces): List<Refinement> = Files.newBufferedReader(file).use { reader ->
        val format = CSVFormat.DEFAULT.builder().setCommentMarker('#').setIgnoreEmptyLines(true).setTrim(true)
            .setHeader().setSkipHeaderRecord(true).get()
        format.parse(reader).mapNotNull { row ->
            try {
                // Each kind is refined on its own
                if (AmenityKind.valueOf(row["kind"].uppercase()) != places.kind) return@mapNotNull null
                val field = RefinedField.valueOf(row["field"].uppercase())
                require(field in ROW_FIELDS + places.kind.columns) { "${places.kind} has no $field that can be corrected" }
                val id = places.id(row["source_id"], row["external_id"])
                if (id == null) importLog.warn("  correction for an unknown place: {} {} {}", row["source_id"], row["external_id"], row["kind"])
                id?.takeIf(places::covers)?.let { Refinement(it, field, value(field, row["value"], places, row["source_id"]), row["reason"].ifEmpty { "by hand" }) }
            } catch (error: IllegalArgumentException) {
                throw IllegalArgumentException("$file, entry ${row.recordNumber}: ${error.message}", error)
            }
        }
    }

    private fun value(field: RefinedField, text: String, places: RefinablePlaces, sourceId: String): String? =
        if (field != RefinedField.DUPLICATE_OF) field.parse(text)
        // The file has the id of the source, because our own changes with every reset
        else text.ifEmpty { null }?.let { requireNotNull(places.id(sourceId, it)) { "No place $it" }.toString() }

    private companion object {
        val ROW_FIELDS = listOf(RefinedField.HIDDEN, RefinedField.DUPLICATE_OF)
    }
}
