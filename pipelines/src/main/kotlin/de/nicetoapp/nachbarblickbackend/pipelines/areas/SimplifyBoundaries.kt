package de.nicetoapp.nachbarblickbackend.pipelines.areas

import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import org.locationtech.jts.coverage.CoverageSimplifier
import org.locationtech.jts.coverage.CoverageUnion

/** Boundaries with fewer points, so that the map loads fast. Those of a district are put together from its municipalities, so both fit */
object SimplifyBoundaries : PipelineStep<Areas> {
    override val name = "simplify_boundaries"

    override fun refine(data: Areas, report: PipelineReport): Areas {
        // All together, otherwise gaps appear between neighbours
        val simplified = CoverageSimplifier.simplify(data.municipalities.map { it.shapes.boundary.toGeometry() }.toTypedArray(), TOLERANCE_M)
        val byDistrict = data.municipalities.map { it.key.district }.zip(simplified).groupBy({ it.first }, { it.second })
        return data.copy(
            districts = data.districts.map {
                val parts = requireNotNull(byDistrict[it.key]) { "District ${it.key} has no municipalities" }
                it.copy(shapes = it.shapes.copy(simplified = CoverageUnion.union(parts.toTypedArray()).toShape(it.shapes.boundary.srid)))
            },
            municipalities = data.municipalities.zip(simplified) { it, shape ->
                it.copy(shapes = it.shapes.copy(simplified = shape.toShape(it.shapes.boundary.srid)))
            },
        )
    }

    private const val TOLERANCE_M = 20.0
}
