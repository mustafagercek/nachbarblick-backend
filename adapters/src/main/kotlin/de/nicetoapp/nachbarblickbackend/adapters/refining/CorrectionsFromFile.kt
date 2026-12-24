package de.nicetoapp.nachbarblickbackend.adapters.refining

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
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
                val kind = AmenityKind.valueOf(row["kind"].uppercase())
                val field = RefinedField.valueOf(row["field"].uppercase())
                require(field !in setOf(RefinedField.NAME, RefinedField.WEBSITE) || !kind.personalNames) { "$kind must not have a name or website" }
                val id = places.id(row["source_id"], row["external_id"], kind)
                if (id == null) importLog.warn("  correction for an unknown place: {} {} {}", row["source_id"], row["external_id"], row["kind"])
                id?.takeIf(places::covers)?.let { Refinement(it, field, value(field, row["value"], places, row["source_id"], kind), row["reason"].ifEmpty { "by hand" }) }
            } catch (error: IllegalArgumentException) {
                throw IllegalArgumentException("$file, entry ${row.recordNumber}: ${error.message}", error)
            }
        }
    }

    private fun value(field: RefinedField, text: String, places: RefinablePlaces, sourceId: String, kind: AmenityKind): String? = when (field) {
        RefinedField.HIDDEN, RefinedField.IS_PRIVATE -> text.lowercase().toBooleanStrict().toString()
        RefinedField.SCHOOL_TYPES -> text.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            .map { SchoolType.valueOf(it.uppercase()) }.distinct().joinToString(",", "{", "}") { it.name.lowercase() }
        // The file has the id of the source, because our own changes with every reset
        RefinedField.DUPLICATE_OF -> text.ifEmpty { null }
            ?.let { requireNotNull(places.id(sourceId, it, kind)) { "No place $it" }.toString() }
        RefinedField.NAME, RefinedField.ADDRESS, RefinedField.WEBSITE -> text.ifEmpty { null }
    }
}
