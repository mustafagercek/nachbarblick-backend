package de.nicetoapp.nachbarblickbackend.pipelines.areas.steps

import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import org.locationtech.jts.coverage.CoverageSimplifier
import org.locationtech.jts.coverage.CoverageUnion
import org.locationtech.jts.coverage.CoverageValidator
import java.util.Locale
import kotlin.math.abs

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

    override fun check(before: Areas, after: Areas, effect: StepEffect) {
        val original = before.municipalities.map { it.shapes.boundary.toGeometry() }
        val simplified = after.municipalities.map { it.shapes.simplified!!.toGeometry() }
        val points = original.sumOf { it.numPoints }
        val left = simplified.sumOf { it.numPoints }
        effect.show("$points -> $left points (${percent(100.0 * left / points - 100)})")
        if (left >= points) effect.warn("no effect")

        // By how many percent the area of each municipality is different now
        val changes = after.municipalities.map { it.name }.zip(original.zip(simplified) { old, new -> 100 * new.area / old.area - 100 })
        val (name, change) = changes.maxBy { abs(it.second) }
        effect.show("largest change of an area: ${percent(change)} ($name)")
        val distorted = changes.filter { abs(it.second) > MAX_AREA_CHANGE_PERCENT }.sortedByDescending { abs(it.second) }
        if (distorted.isNotEmpty()) {
            effect.warn("${distorted.size} areas changed by more than $MAX_AREA_CHANGE_PERCENT %, e.g. ${distorted.take(3).joinToString { (name, change) -> "$name ${percent(change)}" }}")
        }

        val broken = CoverageValidator.validate(simplified.toTypedArray()).count { it != null }
        effect.show("$broken municipalities with a gap or overlap to a neighbour")
        if (broken > 0) effect.warn("$broken municipalities do not fit to their neighbours")
    }

    private fun percent(value: Double) = String.format(Locale.ROOT, "%+.2f %%", value)

    private const val TOLERANCE_M = 20.0
    private const val MAX_AREA_CHANGE_PERCENT = 1.0
}
