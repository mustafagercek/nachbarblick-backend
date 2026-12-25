package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult

/** Official register of power plants, for one kind of plant */
fun interface EnergyRegister<D> {
    /** All of Germany */
    fun fetch(): RegisterExtract<D>
}

/** Projects of one type */
interface EnergyProjectStore<D> {
    /** Without those that are gone from the source */
    fun count(): Int

    /** All or nothing. Afterwards all municipalities count as "we have data" */
    fun save(projects: List<EnergyProject<D>>, source: Source, fresh: Boolean = false): ImportResult
}
