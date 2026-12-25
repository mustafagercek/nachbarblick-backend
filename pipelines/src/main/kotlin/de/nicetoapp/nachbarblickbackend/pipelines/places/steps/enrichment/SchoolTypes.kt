package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.schoolTypesIn

/**
 * ENRICHMENT of `school_types`: reads the type from the name. One school can have several.
 *
 * Why: most schools have no type in OpenStreetMap, but many have it in their name.
 *
 * Example:
 * ```
 * "Scheffelgymnasium"                        -> {gymnasium}
 * "Schillerschule Grund- und Werkrealschule" -> {primary,hauptschule}
 * "GWRS Kippenheim"                          -> {primary,hauptschule}, from the abbreviation
 * "Schillerschule"                           -> no answer, the next method is asked
 * ```
 */
class SchoolTypeFromName : EnrichmentMethod {
    override val name = "from_name"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        schoolTypesIn(school.name.orEmpty()).takeIf { it.isNotEmpty() }?.let { Refinement.schoolTypes(school.id, it, "from the name") }
    }
}

/**
 * ENRICHMENT of `school_types`: reads the type from the web address. Does not open the website.
 *
 * Why: some schools only have their type there. Weaker than the name, because addresses are often outdated.
 *
 * Example:
 * ```
 * "Pestalozzischule", www.pestalozzi-gms.de      -> {gemeinschaftsschule}
 * "Wilhelm-Röpke-Schule", wrs-ettlingen.de       -> no answer, WRS are its initials and not Werkrealschule
 * "Walahfrid-Strabo Schule", www.ghs-reichenau.de -> no answer, "ghs" is often outdated
 * ```
 */
class SchoolTypeFromWebAddress : EnrichmentMethod {
    override val name = "from_web_address"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        val host = school.website?.substringAfter("://")?.substringBefore('/')?.lowercase() ?: return@mapNotNull null
        if ("seminar" in host) return@mapNotNull null
        // Without the ending, .rs is a country. The words have umlauts, the abbreviations are in capitals
        val words = host.substringBeforeLast('.').replace(OUTDATED, "").replace("ae", "ä").replace("oe", "ö").replace("ue", "ü")
        val types = schoolTypesIn(words, school.name.orEmpty()) + schoolTypesIn(words.uppercase(), school.name.orEmpty())
        if (types.isEmpty()) null else Refinement.schoolTypes(school.id, types, "from the web address").copy(evidence = school.website)
    }

    private companion object {
        // Many schools kept this address after their Hauptschule closed: ghs-reichenau.de is only a Grundschule today
        val OUTDATED = Regex("""\bghs\b""")
    }
}
