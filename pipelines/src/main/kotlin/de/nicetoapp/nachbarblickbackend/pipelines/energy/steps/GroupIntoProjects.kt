package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectStatus
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisteredPlant
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.WindDetails
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineBuilder
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.time.LocalDate

/** Puts plants that belong together into one project. Planned and operating ones are always separate */
abstract class GroupIntoProjects<D> : PipelineBuilder<RegisterExtract<D>, List<EnergyProject<D>>> {
    /** The same for all plants of a project. The phase is added to it */
    protected abstract fun groupId(plant: RegisteredPlant<D>): String
    protected abstract fun projectName(plant: RegisteredPlant<D>): String

    override fun build(data: RegisterExtract<D>, report: PipelineReport): List<EnergyProject<D>> {
        // The phase stays "planned" when a project is approved, and so does the id
        val projects = data.plants.groupBy { "${groupId(it)}:${it.phase.name.lowercase()}" }.map { (id, members) -> toProject(id, members) }
        report.note("${projects.size} projects with ${data.plants.size} plants")
        report.note("${data.withoutMunicipality} without municipality left out")
        return projects
    }

    override fun check(before: RegisterExtract<D>, after: List<EnergyProject<D>>, effect: StepEffect) {
        val largest = after.maxByOrNull { it.plants.size } ?: return
        effect.show("${before.plants.size} plants -> ${after.size} projects, the largest has ${largest.plants.size} (${largest.name})")
        val planned = after.filter { it.expectedStart != null }
        val late = planned.count { it.expectedStart!! < LocalDate.now() }
        if (planned.isNotEmpty()) effect.show("$late of ${planned.size} planned projects should have started already")
        val plants = after.sumOf { it.plants.size }
        if (plants != before.plants.size) effect.warn("${before.plants.size} plants before, but $plants in projects")
    }

    private fun toProject(id: String, members: List<RegisteredPlant<D>>): EnergyProject<D> {
        val sorted = members.sortedBy { it.plant.externalId } // the order of the source must not matter
        val first = sorted.first()
        return EnergyProject(
            externalId = id,
            name = projectName(first),
            municipality = sorted.groupingBy { it.plant.municipality }.eachCount().entries
                .sortedWith(compareBy({ -it.value }, { it.key.value })).first().key,
            status = when (first.phase) {
                Phase.PLANNED -> if (sorted.all { it.approved }) EnergyProjectStatus.APPROVED else EnergyProjectStatus.PLANNED
                Phase.OPERATING -> EnergyProjectStatus.OPERATING
                Phase.DECOMMISSIONED -> EnergyProjectStatus.DECOMMISSIONED
            },
            expectedStart = if (first.phase == Phase.PLANNED) sorted.mapNotNull { it.expectedStart }.minOrNull() else null,
            url = first.url,
            plants = sorted.map { it.plant },
        )
    }
}

/** By name */
object GroupIntoWindParks : GroupIntoProjects<WindDetails>() {
    override val name = "group_into_wind_parks"

    // Two parks in different districts can have the same name
    override fun groupId(plant: RegisteredPlant<WindDetails>) =
        "${plant.plant.municipality.district.value}:${plant.group?.lowercase() ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<WindDetails>) = plant.group ?: "Windrad ${plant.municipalityName}"
}

/** By site */
object GroupIntoSolarParks : GroupIntoProjects<SolarDetails>() {
    override val name = "group_into_solar_parks"

    override fun groupId(plant: RegisteredPlant<SolarDetails>) =
        "solar:${plant.plant.details.kind.name.lowercase()}:${plant.group ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<SolarDetails>) = when (plant.plant.details.kind) {
        SolarKind.OPEN_LAND -> "Solarpark ${plant.municipalityName}"
        SolarKind.ROOF -> "Solardach ${plant.municipalityName}"
    }
}

/** By site */
object GroupIntoBatterySites : GroupIntoProjects<StorageDetails>() {
    override val name = "group_into_battery_sites"

    override fun groupId(plant: RegisteredPlant<StorageDetails>) = "storage:${plant.group ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<StorageDetails>) = "Batteriespeicher ${plant.municipalityName}"
}
