package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.AreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Successors
import de.nicetoapp.nachbarblickbackend.pipelines.areas.sources.MunicipalityChange
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.Plant
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineBuilder
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.time.LocalDate

data class PlantsAndChanges<D>(val extract: RegisterExtract<D>, val changes: List<MunicipalityChange>)

/**
 * The register keeps the key of a municipality that was merged into another one. Such a plant gets the municipality it belongs to today.
 * If the old one was divided, the coordinates decide, without them the one where most residents went.
 */
class MoveToTodaysMunicipality<D>(private val distances: AreaDistances) : PipelineBuilder<PlantsAndChanges<D>, RegisterExtract<D>> {
    override val name = "move_to_todays_municipality"

    override fun build(data: PlantsAndChanges<D>, report: PipelineReport): RegisterExtract<D> {
        val keys = data.extract.plants.map { it.plant.municipality }.toSet()
        val today = distances.knownMunicipalities(keys + data.changes.map { it.new })
        val successors = Successors(today, data.changes)
        val shares = (keys - today).associateWith { successors.of(it, LocalDate.MIN) }.filterValues { it.keys.all(today::contains) }
        // For each plant all municipalities it could be in, the most likely first
        val choices = data.extract.plants.map { it.plant }.filter { it.municipality in shares }
            .associate { plant -> plant.externalId to shares.getValue(plant.municipality).entries.sortedByDescending { it.value }.map { it.key } }
        val nearest = nearest(data.extract.plants.map { it.plant }, choices.filterValues { it.size > 1 })
        return data.extract.copy(
            plants = data.extract.plants.map { registered ->
                val plant = registered.plant
                val municipality = nearest[plant.externalId] ?: choices[plant.externalId]?.first() ?: return@map registered
                registered.copy(plant = plant.copy(municipality = municipality))
            },
        )
    }

    private fun nearest(plants: List<Plant<D>>, choices: Map<String, List<MunicipalityKey>>): Map<String, MunicipalityKey> {
        val pairs = plants.flatMap { plant -> plant.location?.let { at -> choices[plant.externalId]?.map { Triple(plant.externalId, it, at) } }.orEmpty() }
        if (pairs.isEmpty()) return emptyMap()
        return pairs.zip(distances.toMunicipalityKm(pairs.map { it.second to it.third })).groupBy { it.first.first }
            .mapValues { (_, all) -> all.minBy { it.second ?: Double.MAX_VALUE }.first.second }
    }

    override fun check(before: PlantsAndChanges<D>, after: RegisterExtract<D>, effect: StepEffect) {
        val moved = before.extract.plants.zip(after.plants).filter { (old, new) -> old.plant.municipality != new.plant.municipality }
        effect.show("${moved.size} plants moved, from ${moved.map { it.first.plant.municipality }.distinct().size} former municipalities")
        moved.take(3).forEach { (old, new) -> effect.show("  ${old.municipalityName}: ${old.plant.municipality.value} -> ${new.plant.municipality.value}") }
    }
}
