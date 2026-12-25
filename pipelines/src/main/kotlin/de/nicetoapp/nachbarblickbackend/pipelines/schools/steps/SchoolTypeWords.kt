package de.nicetoapp.nachbarblickbackend.pipelines.schools.steps

import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType

/**
 * The types a text names: "Grund- und Realschule", "GMS Eschach". Empty if none.
 * [school]: the name, if [text] is something else like a web address. In "ghs-pf.de" of the Gustav-Heinemann-Schule the
 * letters are its initials and not Grund- und Hauptschule.
 */
fun schoolTypesIn(text: String, school: String = ""): Set<SchoolType> {
    val short = text.split(NO_LETTER).mapNotNull { word -> ABBREVIATIONS[word]?.takeIf { word !in initials(school) } }.flatten()
    return WORDS.filterValues { it.containsMatchIn(text) }.keys + short
}

/** "Wilhelm-Röpke-Schule" and "Wilhelm-Röpkeschule": WRS */
private fun initials(school: String) = school.split(NO_LETTER).filter { it.isNotEmpty() }.joinToString("") {
    val joined = it.length > "schule".length && it.endsWith("schule", ignoreCase = true)
    it.take(1).uppercase() + if (joined) "S" else ""
}

private val NO_LETTER = Regex("""[^\p{L}]+""")

private val WORDS = mapOf(
    SchoolType.PRIMARY to "grundschul|grund-|grund (und|&)",
    SchoolType.HAUPTSCHULE to "hauptschul|haupt-|werkreal",
    SchoolType.REALSCHULE to "(?<!werk)real(schul|-)",
    SchoolType.GEMEINSCHAFTSSCHULE to "gemeinschaftsschul|gemeinschafts-",
    SchoolType.GYMNASIUM to "gymnasi",
    SchoolType.WALDORF to "waldorf",
    SchoolType.SPECIAL_NEEDS to "sbbz|sonderpäd|sonderschul|förderschul|förderzentr|beratungszentrum|" +
        "hörgeschädigt|sehbehindert|blindenschul|sprachheil|körperbehindert",
    SchoolType.VOCATIONAL to "beruf|gewerblich|gewerbeschul|kaufmänn|hauswirtschaftl|fachschul|handelsschul|pflegeschul|" +
        "krankenpflege|altenpflege|physiotherap|ergotherap",
).mapValues { Regex(it.value, RegexOption.IGNORE_CASE) }

private val ABBREVIATIONS = mapOf(
    "GS" to setOf(SchoolType.PRIMARY),
    "WRS" to setOf(SchoolType.HAUPTSCHULE),
    "RS" to setOf(SchoolType.REALSCHULE),
    "GMS" to setOf(SchoolType.GEMEINSCHAFTSSCHULE),
    "GHRS" to setOf(SchoolType.PRIMARY, SchoolType.HAUPTSCHULE, SchoolType.REALSCHULE),
) + listOf("GHS", "GWRS", "GHWRS", "GWHRS").associateWith { setOf(SchoolType.PRIMARY, SchoolType.HAUPTSCHULE) }
