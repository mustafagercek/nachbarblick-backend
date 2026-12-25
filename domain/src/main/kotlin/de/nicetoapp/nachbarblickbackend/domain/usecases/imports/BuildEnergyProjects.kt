package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectStatus
import de.nicetoapp.nachbarblickbackend.domain.model.ImportIssue
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.RegisteredPlant
import de.nicetoapp.nachbarblickbackend.domain.model.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.domain.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.model.WindDetails
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaDistances
import de.nicetoapp.nachbarblickbackend.domain.ports.EnergyProjectStore
import de.nicetoapp.nachbarblickbackend.domain.ports.EnergyRegister
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer

/** All wind turbines on land, grouped into wind parks by name */
class BuildWindTurbines(
    source: Source, register: EnergyRegister<WindDetails>, distances: AreaDistances, store: EnergyProjectStore<WindDetails>,
) : BuildEnergyProjects<WindDetails>("wind_turbines", source, register, distances, store) {

    override fun isLargeEnough(plant: RegisteredPlant<WindDetails>) = plant.plant.powerMw >= 0.1

    // Two parks in different districts can have the same name
    override fun groupId(plant: RegisteredPlant<WindDetails>) =
        "${plant.plant.municipality.district.value}:${plant.group?.lowercase() ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<WindDetails>) = plant.group ?: "Windrad ${plant.municipalityName}"
}

/** Solar on open land, and only very large systems on roofs. Grouped by site */
class BuildSolarParks(
    source: Source, register: EnergyRegister<SolarDetails>, distances: AreaDistances, store: EnergyProjectStore<SolarDetails>,
) : BuildEnergyProjects<SolarDetails>("solar_parks", source, register, distances, store) {

    override fun isLargeEnough(plant: RegisteredPlant<SolarDetails>) = plant.plant.powerMw >= when (plant.plant.details.kind) {
        SolarKind.OPEN_LAND -> 0.1
        SolarKind.ROOF -> 1.0
    }

    override fun groupId(plant: RegisteredPlant<SolarDetails>) =
        "solar:${plant.plant.details.kind.name.lowercase()}:${plant.group ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<SolarDetails>) = when (plant.plant.details.kind) {
        SolarKind.OPEN_LAND -> "Solarpark ${plant.municipalityName}"
        SolarKind.ROOF -> "Solardach ${plant.municipalityName}"
    }
}

/** Large batteries, grouped by site */
class BuildBatteryStorages(
    source: Source, register: EnergyRegister<StorageDetails>, distances: AreaDistances, store: EnergyProjectStore<StorageDetails>,
) : BuildEnergyProjects<StorageDetails>("battery_storages", source, register, distances, store) {

    override fun isLargeEnough(plant: RegisteredPlant<StorageDetails>) = plant.plant.powerMw >= 1.0

    override fun groupId(plant: RegisteredPlant<StorageDetails>) = "storage:${plant.group ?: plant.plant.externalId}"

    override fun projectName(plant: RegisteredPlant<StorageDetails>) = "Batteriespeicher ${plant.municipalityName}"
}

/** What all kinds of power plants have in common: take the plants from the schema raw, check them, group them into projects, save */
abstract class BuildEnergyProjects<D>(
    final override val name: String,
    final override val source: Source,
    private val register: EnergyRegister<D>,
    private val distances: AreaDistances,
    private val store: EnergyProjectStore<D>,
) : Importer {

    protected abstract fun isLargeEnough(plant: RegisteredPlant<D>): Boolean

    /** The same for all plants of a project. The phase is added to it */
    protected abstract fun groupId(plant: RegisteredPlant<D>): String
    protected abstract fun projectName(plant: RegisteredPlant<D>): String

    override fun run(fresh: Boolean): ImportResult {
        val extract = register.fetch()
        val issues = mutableListOf<ImportIssue>()
        val plants = extract.plants.distinctBy { it.plant.externalId }
            .filter(::isLargeEnough)
            .let { dropUnknownMunicipalities(it, issues) }
            .let { dropWrongLocations(it, issues) }
        // The phase stays "planned" when a project is approved, and so does the id
        val projects = plants.groupBy { "${groupId(it)}:${it.phase.name.lowercase()}" }.map { (id, members) -> toProject(id, members) }

        val known = store.count()
        if (projects.isEmpty() || projects.size < known * MIN_SHARE) {
            throw SuspiciousImport("Only ${projects.size} projects, we have $known")
        }
        val result = store.save(projects, source, fresh)
        return result.copy(
            notes = result.notes + "${projects.size} projects with ${plants.size} plants" +
                "${extract.withoutMunicipality} without municipality left out",
            issues = result.issues + issues,
        )
    }

    /** Probably merged since. Every project needs a municipality that we have */
    private fun dropUnknownMunicipalities(plants: List<RegisteredPlant<D>>, issues: MutableList<ImportIssue>): List<RegisteredPlant<D>> {
        val known = distances.knownMunicipalities(plants.map { it.plant.municipality }.toSet())
        val (keep, drop) = plants.partition { it.plant.municipality in known }
        drop.mapTo(issues) { ImportIssue(it.plant.externalId, "Unknown municipality ${it.plant.municipality.value}, left out") }
        return keep
    }

    /**
     * Municipality and coordinates are entered separately and sometimes contradict each other, e.g. wind turbines
     * on land with coordinates in the North Sea. A few km are fine, a plant can stand just across the border.
     * Beyond that the plant stays, but without location, otherwise it would be in the wrong place on the map.
     */
    private fun dropWrongLocations(plants: List<RegisteredPlant<D>>, issues: MutableList<ImportIssue>): List<RegisteredPlant<D>> {
        val points = plants.mapNotNull { (plant) -> plant.location?.let { plant.externalId to (plant.municipality to it) } }
        val km = points.map { it.first }.zip(distances.toMunicipalityKm(points.map { it.second })).toMap()
        return plants.map {
            val distance = km[it.plant.externalId] ?: return@map it
            if (distance <= MAX_OFF_KM) return@map it
            issues += ImportIssue(it.plant.externalId, "Location is ${distance.toInt()} km away from its municipality, ignored")
            it.copy(plant = it.plant.copy(location = null))
        }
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

    private companion object {
        const val MAX_OFF_KM = 10.0
        const val MIN_SHARE = 0.5
    }
}
