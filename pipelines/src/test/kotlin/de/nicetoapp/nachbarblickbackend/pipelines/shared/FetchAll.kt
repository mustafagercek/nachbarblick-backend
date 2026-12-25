package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.pipelines.places.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.AmenitySource
import java.time.LocalDate

/** Downloads and interprets in one go */
class Fetched(val dataDate: LocalDate?, val withoutPosition: Int, val records: List<RawRecord>, val amenities: List<Amenity>)

fun AmenitySource.fetchAll() = fetch().let { Fetched(it.dataDate, it.withoutPosition, it.records, interpret(it.records)) }
