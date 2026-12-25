package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.pipelines.areas.AreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep

/**
 * Municipality and coordinates are entered separately and sometimes contradict each other, e.g. wind turbines
 * on land with coordinates in the North Sea. A few km are fine, a plant can stand just across the border.
 * Beyond that the plant stays, but without location, otherwise it would be in the wrong place on the map.
 */
class RemoveWrongLocations<D>(private val distances: AreaDistances) : PipelineStep<RegisterExtract<D>> {
    override val name = "remove_wrong_locations"

    override fun refine(data: RegisterExtract<D>, report: PipelineReport): RegisterExtract<D> {
        val points = data.plants.mapNotNull { (plant) -> plant.location?.let { plant.externalId to (plant.municipality to it) } }
        val km = points.map { it.first }.zip(distances.toMunicipalityKm(points.map { it.second })).toMap()
        return data.copy(
            plants = data.plants.map {
                val distance = km[it.plant.externalId] ?: return@map it
                if (distance <= MAX_OFF_KM) return@map it
                report.issue(it.plant.externalId, "Location is ${distance.toInt()} km away from its municipality, ignored")
                it.copy(plant = it.plant.copy(location = null))
            },
        )
    }

    private companion object {
        const val MAX_OFF_KM = 10.0
    }
}
