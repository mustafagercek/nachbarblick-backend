package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CorrectionSource
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
import org.apache.commons.csv.CSVFormat
import java.nio.file.Files
import java.nio.file.Path

/**
 * CORRECTION: applies what a person has checked, from data/amenity-corrections.csv. Wins over everything else.
 *
 * Why: no rule is always right. A file and not a table, so that the corrections survive a reset of the database.
 *
 * Example:
 * ```
 * osm,w26780451,school,school_types,primary,https://...  -> the type is {primary}, whatever the rules say
 * osm,w1120848917,school,hidden,false,exists             -> shows a place again that a rule has hidden
 * osm,w91433739,school,duplicate_of,,own school          -> undoes a merge
 * ```
 */
class CorrectionsFromFile(private val file: Path) : CorrectionSource {
    override val name = "corrections"

    override fun corrections(places: RefinablePlaces): List<Refinement> = Files.newBufferedReader(file).use { reader ->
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
