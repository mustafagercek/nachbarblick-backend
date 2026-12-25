package de.nicetoapp.nachbarblickbackend.pipelines.places

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementRun
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementStep
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementStore
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage

fun place(id: Int, kind: AmenityKind, vararg values: Pair<RefinedField, String?>, municipality: String = "") =
    values.fold(RefinableAmenity(id, kind, emptyMap(), municipality)) { place, (field, value) -> place.with(field, value) }

fun school(id: Int, name: String?, vararg types: SchoolType, address: String? = null, isPrivate: Boolean? = null, website: String? = null) = place(
    id, AmenityKind.SCHOOL, NAME to name, ADDRESS to address, WEBSITE to website, IS_PRIVATE to isPrivate?.toString(),
    SCHOOL_TYPES to SCHOOL_TYPES.list(types.map { it.name.lowercase() }), municipality = "Aalen",
)

/** Each finding as id, field and value */
internal fun RefinementStep.on(vararg places: RefinableAmenity, pairs: List<Pair<Int, Int>> = emptyList()) =
    refine(FakePlaces(places.first().kind, pairs) { places.toList() }).map { Triple(it.amenityId, it.field, it.value) }

/** [pairs]: what lies inside each other or nearby */
class FakePlaces(override val kind: AmenityKind, private val pairs: List<Pair<Int, Int>> = emptyList(), private val all: () -> List<RefinableAmenity>) : RefinablePlaces {
    override fun all() = all.invoke()
    override fun nested() = pairs
    override fun near(metres: Int) = pairs
    override fun id(sourceId: String, externalId: String): Int? = null
    override fun covers(id: Int) = true
}

/** Applies the findings to the places, like the views in the database */
class FakeStore(private val all: List<RefinableAmenity>) : RefinementStore, RefinementRun {
    val saved = mutableListOf<Pair<String, Refinement>>()
    override fun <T> rebuild(scope: RefineScope, work: (RefinementRun) -> T): T = work(this)
    override fun <T> tryOut(scope: RefineScope, work: (RefinementRun) -> T): T = work(this)
    override fun save(stage: Stage, step: String, order: Int, findings: List<Refinement>) { findings.mapTo(saved) { "$order ${stage.name.lowercase()} $step" to it } }
    override fun rows(kind: AmenityKind) = all.count { it.kind == kind }.let { if (it == 0) emptyMap() else mapOf("osm" to it) }
    override fun places(kind: AmenityKind) = FakePlaces(kind) {
        all.filter { it.kind == kind }.mapNotNull { place ->
            val findings = saved.map { it.second }.filter { it.amenityId == place.id }
            if (findings.any { it.field == HIDDEN || it.field == DUPLICATE_OF }) null else findings.fold(place) { result, finding -> result.with(finding.field, finding.value) }
        }
    }
}
