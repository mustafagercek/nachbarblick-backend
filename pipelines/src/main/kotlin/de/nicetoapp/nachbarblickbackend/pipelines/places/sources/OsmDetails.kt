package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.DoctorDetails
import de.nicetoapp.nachbarblickbackend.domain.model.DoctorSpecialty
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.schoolTypesIn

/** Only what the tags say, few schools have them. The type from the name is a refining step */
internal fun schoolDetails(tags: Map<String, String>): SchoolDetails {
    val name = tags["name"].orEmpty()
    val types = SCHOOL_TYPE_TAGS.flatMap { schoolTypesIn(tags[it].orEmpty()) }.toSet().ifEmpty {
        val primary = tags["isced:level"] in setOf("1", "0;1", "0-1") || PRIMARY_GRADES.matches(tags["grades"].orEmpty()) ||
            tags["school"] in setOf("primary", "elementary")
        if (primary) setOf(SchoolType.PRIMARY) else emptySet()
    }.ifEmpty {
        // Other names are often old ones, so only if the real one says nothing. "Außenstelle der ..." is about another school
        if (schoolTypesIn(name).isNotEmpty()) emptySet()
        else OTHER_NAME_TAGS.mapNotNull { tags[it] }.filterNot { BRANCH.containsMatchIn(it) }.flatMap { schoolTypesIn(it, name) }.toSet()
    }
    val operatorType = tags["operator:type"].orEmpty()
    val operator = tags["operator"].orEmpty()
    val isPrivate = when {
        PUBLIC_TYPE.containsMatchIn(operatorType) -> false
        PRIVATE_TYPE.containsMatchIn(operatorType) -> true
        PUBLIC_OPERATOR.containsMatchIn(operator) -> false
        PRIVATE_OPERATOR.containsMatchIn(operator) -> true
        else -> null
    }
    return SchoolDetails(types, isPrivate)
}

/** About 70 % have a tag. Otherwise the name or description can help, "Kinderarztpraxis". They are not kept */
internal fun doctorDetails(tags: Map<String, String>): DoctorDetails {
    tags[OUR_SPECIALTIES]?.let { ours -> return DoctorDetails(ours.split(';').map { DoctorSpecialty.valueOf(it.uppercase()) }.toSet()) }
    val tagged = tags["healthcare:speciality"].orEmpty().split(';', ',').mapNotNull { SPECIALTIES[it.trim().lowercase()] }.flatten().toSet()
    return DoctorDetails(
        tagged.ifEmpty {
            val text = listOf("name", "official_name", "description", "operator").mapNotNull { tags[it] }.joinToString(" | ")
            SPECIALTY_WORDS.filterValues { it.containsMatchIn(text) }.keys
        }.ifEmpty { if (tags["healthcare"] == "psychotherapist") setOf(DoctorSpecialty.PSYCHOTHERAPY) else emptySet() },
    )
}

private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val SCHOOL_TYPE_TAGS = listOf("school:de", "school:DE", "school")
private val OTHER_NAME_TAGS = listOf("official_name", "alt_name", "short_name", "description")
private val BRANCH = words("außenstelle|ehemalig|früher")
private val PRIMARY_GRADES = Regex("""[01]( ?- ?[1-4])?""")
private val PUBLIC_TYPE = words("^(public|government|local_auth)")
private val PRIVATE_TYPE = words("^(private|religious|ngo|business|association|foundation|charit)")
private val PUBLIC_OPERATOR = words(
    """^(träger: ?)?(stadt|stadtverwaltung|landeshauptstadt|universitätsstadt|gemeinde|gemeindeverwaltungsverband|schulverband|""" +
        """landkreis|landratsamt|staatliches schulamt|land (bw|baden-württemberg))\b|^[\p{L}-]+kreis$|^amt für schule""",
)
private val PRIVATE_OPERATOR = words("""\be\. ?v\.|gmbh\b|\beg$|stiftung|diakoni|kongregation|schulwerk""")

private val SPECIALTIES: Map<String, Set<DoctorSpecialty>> = DoctorSpecialty.entries.associate { it.name.lowercase() to setOf(it) } + mapOf(
    "psychotherapist" to setOf(DoctorSpecialty.PSYCHOTHERAPY),
    "psychotherapie" to setOf(DoctorSpecialty.PSYCHOTHERAPY),
    "depth" to setOf(DoctorSpecialty.PSYCHOTHERAPY), // two methods of psychotherapy
    "behavior" to setOf(DoctorSpecialty.PSYCHOTHERAPY),
    "neuropsychiatry" to setOf(DoctorSpecialty.NEUROLOGY, DoctorSpecialty.PSYCHIATRY),
    "dermatovenereology" to setOf(DoctorSpecialty.DERMATOLOGY),
    "venereology" to setOf(DoctorSpecialty.DERMATOLOGY),
    "otorhinolaryngology" to setOf(DoctorSpecialty.OTOLARYNGOLOGY),
    "eye" to setOf(DoctorSpecialty.OPHTHALMOLOGY),
    "eye_specialist_and_surgeon" to setOf(DoctorSpecialty.OPHTHALMOLOGY),
    "family_medicine" to setOf(DoctorSpecialty.GENERAL),
    "diagnostic_radiology" to setOf(DoctorSpecialty.RADIOLOGY),
    "dialysis" to setOf(DoctorSpecialty.NEPHROLOGY),
    "trauma" to setOf(DoctorSpecialty.SURGERY),
    "vascular_surgery" to setOf(DoctorSpecialty.SURGERY),
)
private val SPECIALTY_WORDS = mapOf(
    DoctorSpecialty.GENERAL to words("hausarzt|hausärzt|allgemeinmed|allgemeinarzt|allgemeinärzt"),
    DoctorSpecialty.INTERNAL to words("internist|innere med|innere- (und|&)"),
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
    DoctorSpecialty.CHILD_PSYCHIATRY to words("jugendpsychiat"),
    DoctorSpecialty.PSYCHIATRY to words("(?<!jugend)psychiat"),
    DoctorSpecialty.PSYCHOTHERAPY to words("psychotherap"),
    DoctorSpecialty.GASTROENTEROLOGY to words("gastroenterolog"),
    DoctorSpecialty.PULMONOLOGY to words("pneumolog|lungenarzt|lungenärzt|lungenfach"),
    DoctorSpecialty.NEPHROLOGY to words("nephrolog|dialyse"),
    DoctorSpecialty.ONCOLOGY to words("onkolog"),
    DoctorSpecialty.RHEUMATOLOGY to words("rheumatolog"),
    DoctorSpecialty.DIABETOLOGY to words("diabetolog"),
    DoctorSpecialty.ENDOCRINOLOGY to words("endokrinolog"),
    DoctorSpecialty.ALLERGOLOGY to words("allergolog"),
    // Not the surgeons for jaws, those are dentists too
    DoctorSpecialty.SURGERY to words("(?<!gesichts|gesicht|kiefer|oral|mkg-|plastische )chirurg"),
    DoctorSpecialty.PLASTIC_SURGERY to words("plastische (und ästhetische )?chirurg"),
    DoctorSpecialty.ANAESTHETICS to words("anästhes"),
)
