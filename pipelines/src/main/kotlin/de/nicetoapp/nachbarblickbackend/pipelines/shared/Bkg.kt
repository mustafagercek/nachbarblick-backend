package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.Source

/** Areas and residents both come from this data set of the Federal Agency for Cartography and Geodesy */
val VG250_EW = Source(
    id = "vg250-ew",
    name = "Verwaltungsgebiete 1:250 000 mit Einwohnerzahlen (VG250-EW)",
    url = "https://daten.gdz.bkg.bund.de/produkte/vg/vg250-ew_ebenen_1231/",
    license = "dl-de/by-2-0",
    attribution = "© GeoBasis-DE / BKG, Einwohner: Statistisches Bundesamt, dl-de/by-2-0",
)

/** GF: only these rows are land. Others are water and would be the same area twice */
internal const val LAND = 4
