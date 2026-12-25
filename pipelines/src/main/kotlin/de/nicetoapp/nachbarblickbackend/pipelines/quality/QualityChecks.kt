package de.nicetoapp.nachbarblickbackend.pipelines.quality

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind.*

/**
 * [filled]: condition in SQL. [neededIf]: only these rows need it.
 * [required]: counts for "complete". The others are only useful, e.g. an address, because the place is on the map anyway
 */
internal class QualityField(val name: String, val filled: String = "$name IS NOT NULL", val required: Boolean = true, val neededIf: String = "true")

/** What to measure for a table or view. [group]: column that splits it, [from]: if it is more than the table */
internal class QualityCheck(val table: String, vararg val fields: QualityField, val group: String? = null, val from: String = table, val where: String = "true")

/** For a new table: add it here, a test checks that none is missing */
internal val QUALITY_CHECKS: List<QualityCheck> = run {
    fun list(kinds: Collection<AmenityKind>) = kinds.joinToString(", ", "(", ")") { "'${it.name.lowercase()}'" }
    val nameless = list(AmenityKind.entries.filter { it.personalNames } + listOf(PLAYGROUND, PARK, SPORTS_FACILITY, ATM, PARCEL_LOCKER, RECYCLING_CENTRE, CHARGING_STATION))
    val withoutWebsite = list(AmenityKind.entries.filter { it.personalNames } + listOf(PLAYGROUND, PARK, ATM, PARCEL_LOCKER, CHARGING_STATION))
    val withoutAddress = list(listOf(PLAYGROUND, PARK, SPORTS_FACILITY, ATM, PARCEL_LOCKER, RECYCLING_CENTRE))
    val present = "missing_since IS NULL"
    val amenity = arrayOf(
        QualityField("name", neededIf = "kind NOT IN $nameless"),
        QualityField("address", required = false, neededIf = "kind NOT IN $withoutAddress"),
        QualityField("website", required = false, neededIf = "kind NOT IN $withoutWebsite"),
    )
    val school = arrayOf(QualityField("school_types", "cardinality(school_types) > 0"), QualityField("is_private"))
    val doctor = arrayOf(QualityField("specialties", "cardinality(specialties) > 0"))
    val hospital = arrayOf(QualityField("beds"), QualityField("emergency_level"), QualityField("departments", "cardinality(departments) > 0"))
    val charging = arrayOf(QualityField("plug_types", "cardinality(plug_types) > 0"), QualityField("operating_since", required = false))
    listOf(
        QualityCheck("districts", QualityField("boundary"), QualityField("area_km2"), QualityField("district_type")),
        QualityCheck(
            "municipalities", QualityField("boundary"), QualityField("center_point"), QualityField("area_km2"),
            QualityField(
                "population", "EXISTS (SELECT FROM population p WHERE p.municipality_key = municipalities.key)",
                neededIf = "municipality_type <> 'unincorporated'",
            ),
        ),
        QualityCheck(
            "broadband_coverage", QualityField("fiber_percent"), QualityField("gigabit_percent"), QualityField("mbit_100_percent"),
            QualityField("mobile_5g_percent"),
        ),
        QualityCheck(
            "energy_projects", QualityField("expected_start", neededIf = "status IN ('planned', 'approved')"), QualityField("source_url", required = false),
            group = "type", where = present,
        ),
        QualityCheck("wind_turbines", QualityField("location"), QualityField("hub_height_m"), QualityField("rotor_diameter_m"), QualityField("power_mw"), where = present),
        QualityCheck("solar_parks", QualityField("location"), QualityField("kind"), QualityField("power_mw"), QualityField("area_ha", required = false, neededIf = "kind = 'open_land'"), where = present),
        QualityCheck("battery_storages", QualityField("location"), QualityField("power_mw"), QualityField("capacity_mwh"), where = present),
        QualityCheck(
            "development_plans", QualityField("use"), QualityField("location"), QualityField("area_ha", required = false), QualityField("boundary", required = false),
            QualityField("source_url", required = false), where = present,
        ),
        QualityCheck("public_transport_stations", QualityField("municipality_key", required = false), QualityField("location"), where = present),
        QualityCheck("public_transport_connections", QualityField("departures_per_weekday", "departures_per_weekday > 0")),
        QualityCheck("raw.bkg_areas", QualityField("area"), where = present),
        QualityCheck("raw.bkg_population", QualityField("residents", "data->>'EWZ' <> ''"), where = present),
        QualityCheck("raw.destatis_municipality_changes", QualityField("date", "data->>'Wirksamkeitsdatum statistisch' <> ''"), where = present),
        QualityCheck("raw.mastr_wind_turbines", QualityField("location"), where = present),
        QualityCheck("raw.mastr_solar_parks", QualityField("location"), where = present),
        QualityCheck("raw.mastr_battery_storages", QualityField("location"), where = present),
        QualityCheck("raw.osm_places", QualityField("location"), where = present),
        QualityCheck("raw.bnetza_charging_units", QualityField("location"), where = present),
        QualityCheck("raw.klinikatlas_hospitals", QualityField("location"), where = present),
        // intake_... is how the sources deliver it, the same name without it is the refined result
        QualityCheck("intake_amenities", *amenity, group = "kind"), QualityCheck("amenities", *amenity, group = "kind"),
        QualityCheck("intake_schools", *school), QualityCheck("schools", *school),
        QualityCheck("intake_doctors", *doctor), QualityCheck("doctors", *doctor),
        QualityCheck("intake_hospitals", *hospital), QualityCheck("hospitals", *hospital),
        QualityCheck("intake_charging_stations", *charging), QualityCheck("charging_stations", *charging),
    )
}

/** Only about how we import and refine, nothing the app shows. And population: a row always has its number, missing ones are measured with the municipalities */
internal val NOT_MEASURED = setOf("population", "sources", "table_sources", "source_coverage", "import_runs", "import_issues", "amenity_refinements", "flyway_schema_history", "spatial_ref_sys")
