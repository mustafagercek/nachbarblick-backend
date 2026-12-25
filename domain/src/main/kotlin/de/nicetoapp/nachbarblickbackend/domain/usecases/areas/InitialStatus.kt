package de.nicetoapp.nachbarblickbackend.domain.usecases.areas

import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus

private val PILOT = DistrictKey("08136") // Ostalbkreis

/** Of a district that is new. Later it is changed by hand and stays */
fun initialStatus(district: DistrictKey) = if (district == PILOT) DistrictStatus.ACTIVE else DistrictStatus.NONE
