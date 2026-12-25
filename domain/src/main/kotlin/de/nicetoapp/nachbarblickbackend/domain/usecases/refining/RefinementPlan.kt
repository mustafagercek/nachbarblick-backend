package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.ports.CorrectionSource

/** All assembly lines, one for each kind of place. [corrections] is the last station of every line and always wins */
class RefinementPlan(private val lines: List<AssemblyLine>, private val corrections: List<CorrectionSource> = emptyList()) {
    init {
        require(lines.map { it.kind }.toSet().size == lines.size) { "A kind has two assembly lines" }
        for (kind in lines.map { it.kind }) {
            val names = steps(kind).map { it.name }
            require(names.toSet().size == names.size) { "$kind has two steps with the same name" }
        }
    }

    internal fun kinds(scope: RefineScope): List<AmenityKind> = lines.map { it.kind }.filter { scope.kinds.isEmpty() || it in scope.kinds }

    /** [only]: just what it takes to see how good the methods for this column are */
    internal fun stations(kind: AmenityKind, only: RefinedField? = null): List<Station> {
        val stations = lines.first { it.kind == kind }.stations(only)
        if (only != null || corrections.isEmpty()) return stations
        return stations + Station(Stage.CORRECTION, corrections.map(::Correct), corrections.map { it.name })
    }

    internal fun steps(kind: AmenityKind, only: RefinedField? = null): List<RefinementStep> = stations(kind, only).flatMap { it.steps }
}
