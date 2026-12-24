package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.domain.model.DoctorDetails
import de.nicetoapp.nachbarblickbackend.domain.model.DoctorSpecialty
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType

/**
 * Few schools have tags for their type, but many have it in their name: "Remstal-Gymnasium".
 * About half stay unknown, e.g. "Schillerschule". For private or not it is about 90 %.
 */
internal fun schoolDetails(tags: Map<String, String>): SchoolDetails {
    val names = listOf("name", "official_name", "school:de").mapNotNull(tags::get).joinToString(" ")
    val types = SCHOOL_WORDS.filterValues { it.containsMatchIn(names) }.keys.ifEmpty {
        val primary = tags["isced:level"] == "1" || tags["grades"] == "1-4" || tags["school"] in setOf("primary", "elementary")
        if (primary) setOf(SchoolType.PRIMARY) else emptySet()
    }
    val operatorType = tags["operator:type"].orEmpty()
    val isPrivate = when {
        PUBLIC_TYPE.containsMatchIn(operatorType) -> false
        PRIVATE_TYPE.containsMatchIn(operatorType) -> true
        PRIVATE_NAME.containsMatchIn(names) -> true
        PUBLIC_OPERATOR.containsMatchIn(tags["operator"].orEmpty()) -> false
        else -> null
    }
    return SchoolDetails(types, isPrivate)
}

/** About 70 % have a tag. Otherwise the name can help, "Kinderarztpraxis". The name itself is not kept */
internal fun doctorDetails(tags: Map<String, String>): DoctorDetails {
    val tagged = tags["healthcare:speciality"].orEmpty().split(';', ',').mapNotNull { SPECIALTIES[it.trim().lowercase()] }.toSet()
    return DoctorDetails(tagged.ifEmpty { SPECIALTY_WORDS.filterValues { it.containsMatchIn(tags["name"].orEmpty()) }.keys })
}

private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val SCHOOL_WORDS = mapOf(
    SchoolType.PRIMARY to words("grundschul|grund-"),
    SchoolType.HAUPTSCHULE to words("hauptschul|haupt-|werkreal"),
    SchoolType.REALSCHULE to words("(?<!werk)real(schul|-)"),
    SchoolType.GEMEINSCHAFTSSCHULE to words("gemeinschaftsschul"),
    SchoolType.GYMNASIUM to words("gymnasi"),
    SchoolType.WALDORF to words("waldorf"),
    SchoolType.SPECIAL_NEEDS to words("sbbz|sonderpäd|sonderschul|förderschul|förderzentr|beratungszentrum"),
    SchoolType.VOCATIONAL to words("beruf|gewerblich|gewerbeschul|kaufmänn|hauswirtschaftl|fachschul|handelsschul|pflegeschul"),
)
private val PUBLIC_TYPE = words("^(public|government|local_auth)")
private val PRIVATE_TYPE = words("^(private|religious|ngo|business|association|foundation|charit)")

// Not "evangelisch" or "katholisch": in some states these are public schools
private val PRIVATE_NAME = words("""\bprivat|\bfreie[rsn]? .*schul|waldorf""")
private val PUBLIC_OPERATOR = words("""^(stadt|stadtverwaltung|gemeinde|landkreis|landratsamt|land baden-württemberg)\b""")

private val SPECIALTIES = DoctorSpecialty.entries.associateBy { it.name.lowercase() } + mapOf(
    "psychotherapist" to DoctorSpecialty.PSYCHOTHERAPY,
    "dermatovenereology" to DoctorSpecialty.DERMATOLOGY,
)
private val SPECIALTY_WORDS = mapOf(
    DoctorSpecialty.GENERAL to words("hausarzt|hausärzt|allgemeinmed|allgemeinarzt|allgemeinärzt"),
    DoctorSpecialty.INTERNAL to words("internist|innere med"),
    DoctorSpecialty.PAEDIATRICS to words("kinderarzt|kinderärzt|kinder- und jugend(?!psych)|kinderheilk"),
    DoctorSpecialty.GYNAECOLOGY to words("frauenarzt|frauenärzt|frauenheilk|gynäk"),
    DoctorSpecialty.OPHTHALMOLOGY to words("augenarzt|augenärzt|augenheilk|augenklinik|augenzentrum|augenpraxis"),
    DoctorSpecialty.ORTHOPAEDICS to words("orthop"),
    DoctorSpecialty.DERMATOLOGY to words("hautarzt|hautärzt|dermatolog"),
    DoctorSpecialty.OTOLARYNGOLOGY to words("""\bhno\b|hals-nasen"""),
    DoctorSpecialty.UROLOGY to words("urolog"),
    DoctorSpecialty.CARDIOLOGY to words("kardiolog"),
    DoctorSpecialty.RADIOLOGY to words("radiolog"),
    DoctorSpecialty.NEUROLOGY to words("neurolog"),
)
