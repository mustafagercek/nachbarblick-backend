package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/** How many visible places there are, and how many of them have a field */
data class PlaceCount(val total: Int, val filled: Map<RefinedField, Int>) {
    fun percent(field: RefinedField): Double? = filled[field]?.takeIf { total > 0 }?.let { it * 100.0 / total }
}

/**
 * What a step did to the places of one kind.
 * [new]: values nobody knew before. [lost]: places that had a value and now have none, also not where they were merged into
 */
data class KindChange(val before: PlaceCount, val after: PlaceCount, val new: Map<RefinedField, Int>, val lost: Map<RefinedField, List<String>>) {
    /** In percentage points, 0 if there is nothing to compare */
    fun points(field: RefinedField): Double = (after.percent(field) ?: return 0.0) - (before.percent(field) ?: return 0.0)
}

/** What a step says about schools where the source knows the answer. [partly]: some types are right, others missing or too many */
data class Agreement(val agree: Int, val partly: List<String>, val contradict: List<String>) {
    val total get() = agree + partly.size + contradict.size
    val percent get() = agree * 100.0 / total
}

/**
 * [kinds]: only those the step changed. [schools]: all of them after the step.
 * [suspicious]: schools the step hides although the source knows their type
 */
data class StepCheck(
    val step: String, val guesses: Boolean, val findings: Map<RefinedField, Int>, val kinds: Map<AmenityKind, KindChange>, val schools: PlaceCount,
    val agreement: Map<RefinedField, Agreement>, val suspicious: List<String>,
) {
    /** What made the data worse, or is wrong too often. Empty = fine */
    val warnings: List<String> = buildList {
        for ((kind, change) in kinds) for (field in change.before.filled.keys) {
            val lost = change.lost[field].orEmpty()
            val points = change.points(field)
            if (lost.isNotEmpty()) add("worse: ${lost.size} ${kind.text} lost their ${field.text}, e.g. ${lost.take(3).joinToString()}")
            else if (points <= -MAX_DROP && change.after.total >= ENOUGH) {
                add("worse: ${field.text} of ${kind.text} fell by ${"%.1f".format(java.util.Locale.ROOT, -points)} points")
            }
        }
        for ((field, result) in agreement) if (result.total >= ENOUGH && result.percent < MIN_AGREEMENT) {
            add("fine-tune: ${field.text} is right in only ${result.agree} of ${result.total} cases the source knows, should be $MIN_AGREEMENT %")
        }
    }

    /** Then the step can go, if that stays so. Only says something after a run for all areas */
    val isUseless get() = guesses && findings.isEmpty()

    companion object {
        /** Merging and hiding shift the shares a little */
        const val MAX_DROP = 0.5
        const val MIN_AGREEMENT = 95
        /** With fewer cases a percentage says nothing */
        const val ENOUGH = 20
    }
}

private val Enum<*>.text get() = name.lowercase()

/** Runs [steps] one after the other, each on the result of those before it, and measures the places after each one */
internal fun refineAndCheck(
    steps: List<RefinementStep>, places: RefinablePlaces, save: (RefinementStep, Int, List<Refinement>) -> Unit,
    started: (String) -> Unit, done: (StepCheck) -> Unit,
): List<StepCheck> {
    // Nothing is refined yet, so this is what the source says
    val current = AmenityKind.entries.associateWithTo(LinkedHashMap()) { places.of(it) }
    val kindOf = current.values.flatten().associate { it.id to it.kind }
    val source = current.getValue(AmenityKind.SCHOOL).associateBy { it.id }
    return steps.mapIndexed { order, step ->
        started(step.name)
        val agreement = if (step.guesses) compare(step.refine(WithoutAnswers(places, source)), source) else emptyMap()
        val findings = step.refine(places)
        save(step, order, findings)
        // A correction can show a hidden place again, its kind is unknown here
        val touched = if (findings.any { it.amenityId !in kindOf }) AmenityKind.entries else findings.map { kindOf.getValue(it.amenityId) }.distinct().sorted()
        val kinds = touched.associateWith { kind ->
            val after = places.of(kind)
            change(kind, current.getValue(kind), after, findings).also { current[kind] = after }
        }
        val suspicious = findings.filter { it.field == HIDDEN && it.value == "true" }.mapNotNull { finding ->
            source[finding.amenityId]?.takeIf { it.schoolTypes.isNotEmpty() }?.let { "${it.name ?: "without a name"} ${it.typesAsText()}: ${finding.reason}" }
        }
        val schools = count(AmenityKind.SCHOOL, current.getValue(AmenityKind.SCHOOL))
        StepCheck(step.name, step.guesses, findings.groupingBy { it.field }.eachCount(), kinds, schools, agreement, suspicious).also(done)
    }
}

private fun fields(kind: AmenityKind) = listOfNotNull(
    NAME.takeIf { !kind.personalNames }, ADDRESS, WEBSITE.takeIf { !kind.personalNames },
    SCHOOL_TYPES.takeIf { kind == AmenityKind.SCHOOL }, IS_PRIVATE.takeIf { kind == AmenityKind.SCHOOL },
)

internal fun RefinableAmenity.knows(field: RefinedField) = when (field) {
    NAME -> name != null
    ADDRESS -> address != null
    WEBSITE -> website != null
    SCHOOL_TYPES -> schoolTypes.isNotEmpty()
    IS_PRIVATE -> isPrivate != null
    HIDDEN, DUPLICATE_OF -> false
}

private fun count(kind: AmenityKind, places: List<RefinableAmenity>) = PlaceCount(places.size, fields(kind).associateWith { field -> places.count { it.knows(field) } })

private fun change(kind: AmenityKind, before: List<RefinableAmenity>, after: List<RefinableAmenity>, findings: List<Refinement>): KindChange {
    val now = after.associateBy { it.id }
    val mergedInto = findings.filter { it.field == DUPLICATE_OF && it.value != null }.associate { it.amenityId to it.value!!.toInt() }
    // Where each place went. Hidden ones went nowhere, that is no loss
    val destination = before.mapNotNull { old -> (now[old.id] ?: now[mergedInto[old.id]])?.let { old to it } }
    val new = mutableMapOf<RefinedField, Int>()
    val lost = mutableMapOf<RefinedField, List<String>>()
    for (field in fields(kind)) {
        val known = destination.filter { (old, _) -> old.knows(field) }
        known.filter { (_, place) -> !place.knows(field) }.map { (old, _) -> old.name ?: "number ${old.id}" }.takeIf { it.isNotEmpty() }?.let { lost[field] = it }
        val knownBefore = known.map { (_, place) -> place.id }.toSet()
        after.count { it.knows(field) && it.id !in knownBefore }.takeIf { it > 0 }?.let { new[field] = it }
    }
    return KindChange(count(kind, before), count(kind, after), new, lost)
}

private fun compare(findings: List<Refinement>, source: Map<Int, RefinableAmenity>): Map<RefinedField, Agreement> =
    listOf(SCHOOL_TYPES, IS_PRIVATE).associateWith { field ->
        var agree = 0
        val partly = mutableListOf<String>()
        val contradict = mutableListOf<String>()
        for (finding in findings.filter { it.field == field }) {
            val school = source[finding.amenityId] ?: continue
            val known = (if (field == SCHOOL_TYPES) school.typesAsText().takeIf { it != "{}" } else school.isPrivate?.toString()) ?: continue
            val example = "${school.name}: step ${finding.value}, source $known"
            when {
                finding.value == known -> agree++
                (values(finding.value) intersect values(known)).isNotEmpty() -> partly += example
                else -> contradict += example
            }
        }
        Agreement(agree, partly, contradict)
    }.filterValues { it.total > 0 }

private fun RefinableAmenity.typesAsText() = Refinement.schoolTypes(id, schoolTypes, "").value!!

private fun values(text: String?) = text.orEmpty().trim('{', '}').split(',').toSet()

/** Hides what the source says about type and private or public. The rest is as the earlier steps left it. Only schools, that saves time */
private class WithoutAnswers(private val places: RefinablePlaces, private val source: Map<Int, RefinableAmenity>) : RefinablePlaces by places {
    override fun nested(kind: AmenityKind) = if (kind == AmenityKind.SCHOOL) places.nested(kind) else emptyList()
    override fun near(kind: AmenityKind, metres: Int) = if (kind == AmenityKind.SCHOOL) places.near(kind, metres) else emptyList()
    override fun of(kind: AmenityKind) = if (kind != AmenityKind.SCHOOL) emptyList() else places.of(kind).map { place ->
        val known = source[place.id] ?: return@map place
        place.copy(
            schoolTypes = if (known.schoolTypes.isEmpty()) place.schoolTypes else emptySet(),
            isPrivate = if (known.isPrivate == null) place.isPrivate else null,
        )
    }
}
